package com.vitallog.health.domain

import com.vitallog.health.data.model.SignalQualityGrade
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class ArtifactFilterResult(
    val cleanedRrMs: List<Double>,
    val artifactIndices: Set<Int>,
    val artifactPct: Float,
    val qualityGrade: SignalQualityGrade
)

data class HrvSpectralResult(
    val vlfPowerMs2: Float,
    val lfPowerMs2: Float,
    val hfPowerMs2: Float,
    val totalPowerMs2: Float,
    val lfHfRatio: Float,
    val lfNu: Float,
    val hfNu: Float,
    val edrBreathsPerMin: Float,
    val peakFrequencyHz: Float
)

data class HrvAnalysisResult(
    val sampleCount: Int,
    val durationSec: Int,
    val cleanedRrMs: List<Double>,
    val artifactIndices: Set<Int>,
    val artifactPct: Float,
    val qualityGrade: SignalQualityGrade,
    val meanRrMs: Float,
    val meanHrBpm: Float,
    val minHrBpm: Float,
    val maxHrBpm: Float,
    val rmssdMs: Float,
    val lnRmssd: Float,
    val hrvScore0to100: Int,
    val sdnnMs: Float,
    val sdsdMs: Float,
    val pnn50Pct: Float,
    val pnn20Pct: Float,
    val triangularIndex: Float,
    val baevskyStressIndex: Float,
    val sd1Ms: Float,
    val sd2Ms: Float,
    val sd1Sd2Ratio: Float,
    val poincareAreaMs2: Float,
    val dfaAlpha1: Float,
    val spectral: HrvSpectralResult
)

data class OrthostaticResult(
    val supineHrBpm: Float,
    val standingHrBpm: Float,
    val deltaHrBpm: Float,
    val supineRmssdMs: Float,
    val standingRmssdMs: Float,
    val deltaLnRmssd: Float,
    val statusLabel: String
)

enum class DfaAlpha1Zone {
    AEROBIC_BASE_Z1_Z2,
    AEROBIC_THRESHOLD_VT1,
    ANAEROBIC_OR_FATIGUE
}

/**
 * Clinical-Grade Heart Rate Variability (HRV) Analysis Engine.
 *
 * Implements Task Force (1996), Kubios HRV, and Plews/Buchheit athletic physiology standards:
 * - Lipponen-style physiological bounds + local-median quotient ectopic beat correction
 * - Time-Domain: Mean RR/HR, rMSSD, ln(rMSSD), SDNN, SDSD, pNN50, pNN20, HRV Triangular Index, Baevsky Stress Index (SI)
 * - Non-Linear: Poincaré SD1, SD2, SD1/SD2, Ellipse Area, Short-Term Detrended Fluctuation Analysis (DFA-α1, n=4..16)
 * - Frequency-Domain: 4 Hz uniform interpolation + linear detrend + Hann window + Radix-2 FFT (VLF, LF, HF, LF/HF, LFnu/HFnu, EDR)
 * - Resonance Breathing RSA Coherence score (0-100) & Orthostatic stress evaluation
 */
object HrvAnalysisEngine {

    private const val MIN_VALID_RR_MS = 280.0   // ~214 bpm upper physiological limit
    private const val MAX_VALID_RR_MS = 2200.0  // ~27 bpm lower physiological limit
    private const val ARTIFACT_THRESHOLD_RATIO = 0.20 // >20% beat-to-beat jump vs local median
    private const val RESAMPLE_HZ = 4.0

    /**
     * Filters physiologically impossible R-R values and ectopic spikes (>20% deviation from local 5-beat median),
     * replacing flagged beats by linear interpolation between the nearest clean neighbors.
     */
    fun filterArtifacts(rawRrMs: List<Double>): ArtifactFilterResult {
        if (rawRrMs.isEmpty()) {
            return ArtifactFilterResult(emptyList(), emptySet(), 100f, SignalQualityGrade.D)
        }

        val finiteRaw = rawRrMs.map { if (it.isFinite()) it else Double.NaN }
        val flagged = HashSet<Int>()

        // Pass 1: Physiological range bounds
        for (i in finiteRaw.indices) {
            val v = finiteRaw[i]
            if (v.isNaN() || v < MIN_VALID_RR_MS || v > MAX_VALID_RR_MS) {
                flagged.add(i)
            }
        }

        // Pass 2: Local 13-beat centered true-median quotient check (12 neighbors -> breakdown point 5 beats,
        // catching isolated ectopics & 2-5 beat consecutive motion bursts without flagging clean boundary beats)
        if (finiteRaw.size >= 5) {
            val validGlobal = finiteRaw.filterIndexed { idx, _ -> idx !in flagged }.sorted()
            val globalMedian = if (validGlobal.isNotEmpty()) medianOfSorted(validGlobal) else 850.0
            val pass2Flagged = HashSet<Int>()
            val radius = 6
            for (i in finiteRaw.indices) {
                if (i in flagged) continue
                val window = mutableListOf<Double>()
                val start = max(0, i - radius)
                val end = min(finiteRaw.lastIndex, i + radius)
                for (j in start..end) {
                    if (j != i && j !in flagged) {
                        window.add(finiteRaw[j])
                    }
                }
                val refMedian = if (window.size >= 3) {
                    window.sort()
                    medianOfSorted(window)
                } else {
                    globalMedian
                }
                if (refMedian > 0.0 && abs(finiteRaw[i] - refMedian) / refMedian > ARTIFACT_THRESHOLD_RATIO) {
                    pass2Flagged.add(i)
                }
            }
            flagged.addAll(pass2Flagged)
        }

        val validValues = finiteRaw.filterIndexed { idx, _ -> idx !in flagged }
        if (validValues.isEmpty()) {
            return ArtifactFilterResult(emptyList(), flagged, 100f, SignalQualityGrade.D)
        }
        val fallbackMedian = validValues.sorted()[validValues.size / 2]

        // Linear interpolation across flagged intervals
        val cleaned = DoubleArray(finiteRaw.size)
        for (i in finiteRaw.indices) {
            if (i !in flagged) {
                cleaned[i] = finiteRaw[i]
            } else {
                var left = i - 1
                while (left >= 0 && left in flagged) left--
                var right = i + 1
                while (right < finiteRaw.size && right in flagged) right++

                cleaned[i] = when {
                    left >= 0 && right < finiteRaw.size -> {
                        val t = (i - left).toDouble() / (right - left).toDouble()
                        finiteRaw[left] + t * (finiteRaw[right] - finiteRaw[left])
                    }
                    left >= 0 -> finiteRaw[left]
                    right < finiteRaw.size -> finiteRaw[right]
                    else -> fallbackMedian
                }
            }
        }

        val artifactPct = (flagged.size.toDouble() / finiteRaw.size.toDouble() * 100.0).toFloat()
        val grade = when {
            artifactPct <= 1.0f && cleaned.size >= 45 -> SignalQualityGrade.A_PLUS
            artifactPct <= 3.0f && cleaned.size >= 30 -> SignalQualityGrade.A
            artifactPct <= 8.0f && cleaned.size >= 20 -> SignalQualityGrade.B
            artifactPct <= 15.0f && cleaned.size >= 10 -> SignalQualityGrade.C
            else -> SignalQualityGrade.D
        }

        return ArtifactFilterResult(
            cleanedRrMs = cleaned.toList(),
            artifactIndices = flagged,
            artifactPct = artifactPct,
            qualityGrade = grade
        )
    }

    /**
     * Runs full clinical HRV analysis on raw R-R interval series (milliseconds).
     * Returns null only if fewer than 5 valid beats remain.
     */
    fun analyze(rawRrMs: List<Double>): HrvAnalysisResult? {
        val filtered = filterArtifacts(rawRrMs)
        val rr = filtered.cleanedRrMs
        if (rr.size < 5) return null

        val n = rr.size
        val durationSec = (rr.sum() / 1000.0).roundToInt().coerceAtLeast(1)
        val meanRr = rr.average()
        val meanHr = (60_000.0 / meanRr).toFloat()
        val minRr = rr.min()
        val maxRr = rr.max()
        val maxHr = (60_000.0 / minRr).toFloat()
        val minHr = (60_000.0 / maxRr).toFloat()

        // SDNN (sample standard deviation of NN intervals)
        val varianceNn = rr.sumOf { (it - meanRr).pow(2) } / (n - 1).coerceAtLeast(1)
        val sdnn = sqrt(varianceNn.coerceAtLeast(0.0))

        // Successive differences
        val diffs = DoubleArray(n - 1) { i -> rr[i + 1] - rr[i] }
        val sqSum = diffs.sumOf { it * it }
        val rmssd = sqrt((sqSum / diffs.size).coerceAtLeast(0.0))
        val lnRmssd = ln(rmssd.coerceAtLeast(1.0))

        // Plews / HRV4Training scaled 0..100 score: ln(rMSSD) typically spans 2.0 (~7ms) to 5.5 (~245ms)
        val hrvScore = ((lnRmssd / 6.5) * 100.0).roundToInt().coerceIn(0, 100)

        val meanDiff = diffs.average()
        val sdsd = if (diffs.size > 1) {
            sqrt((diffs.sumOf { (it - meanDiff).pow(2) } / (diffs.size - 1)).coerceAtLeast(0.0))
        } else {
            rmssd
        }

        val nn50 = diffs.count { abs(it) > 50.0 }
        val nn20 = diffs.count { abs(it) > 20.0 }
        val pnn50 = nn50 * 100.0 / diffs.size
        val pnn20 = nn20 * 100.0 / diffs.size

        // HRV Triangular Index (Task Force 1996: 1/128 s = 7.8125 ms bins)
        val htiBinWidth = 1000.0 / 128.0
        val htiBins = HashMap<Int, Int>()
        for (v in rr) {
            val bin = (v / htiBinWidth).toInt()
            htiBins[bin] = (htiBins[bin] ?: 0) + 1
        }
        val maxBinCount = htiBins.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        val triangularIndex = (n.toDouble() / maxBinCount.toDouble()).toFloat()

        // Baevsky Stress Index (50 ms histogram bins): SI = AMo% / (2 * Mo_s * MxDMn_s)
        val baevskySi = computeBaevskyStressIndex(rr)

        // Non-linear Poincaré SD1 & SD2 (exact geometric formulas matching Kubios)
        val sd1 = sqrt(0.5 * sdsd * sdsd)
        val sd2Squared = (2.0 * sdnn * sdnn - 0.5 * sdsd * sdsd).coerceAtLeast(0.0)
        val sd2 = sqrt(sd2Squared)
        val sd1Sd2Ratio = if (sd2 > 1e-6) (sd1 / sd2).toFloat() else 0f
        val poincareArea = (PI * sd1 * sd2).toFloat()

        // Short-term Detrended Fluctuation Analysis DFA-α1 (n = 4..16 beats)
        val dfaAlpha1 = computeDfaAlpha1(rr)

        // Frequency-Domain FFT Spectrum (4 Hz resampling + Hann window + Radix-2 FFT)
        val spectral = computeSpectralPsd(rr)

        return HrvAnalysisResult(
            sampleCount = n,
            durationSec = durationSec,
            cleanedRrMs = rr,
            artifactIndices = filtered.artifactIndices,
            artifactPct = filtered.artifactPct,
            qualityGrade = filtered.qualityGrade,
            meanRrMs = meanRr.toFloat(),
            meanHrBpm = meanHr,
            minHrBpm = minHr,
            maxHrBpm = maxHr,
            rmssdMs = rmssd.toFloat(),
            lnRmssd = lnRmssd.toFloat(),
            hrvScore0to100 = hrvScore,
            sdnnMs = sdnn.toFloat(),
            sdsdMs = sdsd.toFloat(),
            pnn50Pct = pnn50.toFloat(),
            pnn20Pct = pnn20.toFloat(),
            triangularIndex = triangularIndex,
            baevskyStressIndex = baevskySi,
            sd1Ms = sd1.toFloat(),
            sd2Ms = sd2.toFloat(),
            sd1Sd2Ratio = sd1Sd2Ratio,
            poincareAreaMs2 = poincareArea,
            dfaAlpha1 = dfaAlpha1,
            spectral = spectral
        )
    }

    /**
     * Baevsky's Stress Index (SI) using 50 ms bins:
     * SI = AMo(%) / (2 * Mo(s) * MxDMn(s)). Normal resting ~50..150; high stress >250.
     */
    fun computeBaevskyStressIndex(rrMs: List<Double>): Float {
        if (rrMs.size < 5) return 0f
        val binWidthMs = 50.0
        val counts = HashMap<Int, Int>()
        for (v in rrMs) {
            val idx = (v / binWidthMs).toInt()
            counts[idx] = (counts[idx] ?: 0) + 1
        }
        val modeEntry = counts.maxByOrNull { it.value } ?: return 0f
        val amoPct = modeEntry.value.toDouble() / rrMs.size.toDouble() * 100.0
        val moSec = (modeEntry.key * binWidthMs + binWidthMs * 0.5) / 1000.0
        val mxDmnSec = ((rrMs.max() - rrMs.min()) / 1000.0).coerceAtLeast(0.01)
        return (amoPct / (2.0 * moSec * mxDmnSec)).toFloat().coerceIn(0f, 5000f)
    }

    /**
     * Short-term Detrended Fluctuation Analysis (DFA-α1) over box lengths n = 4..16.
     * Athletic physiology interpretation: ~1.0 at rest, ~0.75 at aerobic threshold (VT1/LT1), <0.5 high fatigue/anaerobic.
     */
    fun computeDfaAlpha1(rrMs: List<Double>): Float {
        val nTotal = rrMs.size
        if (nTotal < 20) return 1.0f
        val mean = rrMs.average()
        val y = DoubleArray(nTotal)
        var acc = 0.0
        for (i in 0 until nTotal) {
            acc += (rrMs[i] - mean)
            y[i] = acc
        }

        val maxBox = min(16, nTotal / 3)
        if (maxBox < 6) return 1.0f

        val logN = mutableListOf<Double>()
        val logF = mutableListOf<Double>()

        for (box in 4..maxBox) {
            val numBoxes = nTotal / box
            if (numBoxes < 2) continue
            var sumSqErr = 0.0
            val count = numBoxes * box
            val meanX = (box - 1) / 2.0
            var varX = 0.0
            for (k in 0 until box) {
                val dx = k - meanX
                varX += dx * dx
            }

            for (b in 0 until numBoxes) {
                val start = b * box
                var meanY = 0.0
                for (k in 0 until box) meanY += y[start + k]
                meanY /= box

                var covXY = 0.0
                for (k in 0 until box) {
                    covXY += (k - meanX) * (y[start + k] - meanY)
                }
                val slope = if (varX > 1e-12) covXY / varX else 0.0
                val intercept = meanY - slope * meanX

                for (k in 0 until box) {
                    val trend = intercept + slope * k
                    val residual = y[start + k] - trend
                    sumSqErr += residual * residual
                }
            }
            val rms = sqrt((sumSqErr / count).coerceAtLeast(0.0))
            if (rms > 1e-9) {
                logN.add(ln(box.toDouble()))
                logF.add(ln(rms))
            }
        }

        if (logN.size < 3) return 1.0f
        val meanLnN = logN.average()
        val meanLnF = logF.average()
        var num = 0.0
        var den = 0.0
        for (i in logN.indices) {
            val dx = logN[i] - meanLnN
            num += dx * (logF[i] - meanLnF)
            den += dx * dx
        }
        val slope = if (den > 1e-12) num / den else 1.0
        return slope.toFloat().coerceIn(0.1f, 2.0f)
    }

    /**
     * Frequency-domain spectral analysis using 4 Hz uniform resampling, linear detrending,
     * Hann windowing, and pure-Kotlin Radix-2 FFT.
     */
    fun computeSpectralPsd(rrMs: List<Double>): HrvSpectralResult {
        if (rrMs.size < 16) {
            return HrvSpectralResult(0f, 0f, 0f, 0f, 0f, 50f, 50f, 14f, 0.23f)
        }

        // Build cumulative time axis in seconds
        val timesSec = DoubleArray(rrMs.size)
        var tAcc = 0.0
        for (i in rrMs.indices) {
            timesSec[i] = tAcc
            tAcc += rrMs[i] / 1000.0
        }
        val totalSec = timesSec.last()
        if (totalSec < 8.0) {
            return HrvSpectralResult(0f, 0f, 0f, 0f, 0f, 50f, 50f, 14f, 0.23f)
        }

        val sampleCount = (totalSec * RESAMPLE_HZ).toInt().coerceIn(32, 4096)
        val uniform = DoubleArray(sampleCount)
        var srcIdx = 0
        for (i in 0 until sampleCount) {
            val t = i / RESAMPLE_HZ
            while (srcIdx < timesSec.lastIndex - 1 && timesSec[srcIdx + 1] < t) {
                srcIdx++
            }
            val t0 = timesSec[srcIdx]
            val t1 = timesSec[srcIdx + 1]
            val frac = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0) else 0.0
            uniform[i] = rrMs[srcIdx] + frac * (rrMs[srcIdx + 1] - rrMs[srcIdx])
        }

        // Linear detrending (removes DC offset & slow drift leakage into VLF/LF)
        val meanX = (sampleCount - 1) / 2.0
        val meanY = uniform.average()
        var cov = 0.0
        var varX = 0.0
        for (i in 0 until sampleCount) {
            val dx = i - meanX
            cov += dx * (uniform[i] - meanY)
            varX += dx * dx
        }
        val slope = if (varX > 1e-12) cov / varX else 0.0
        val intercept = meanY - slope * meanX

        // Next power of 2 FFT length (>= 256 for fine frequency resolution)
        var fftSize = 256
        while (fftSize < sampleCount) fftSize = fftSize shl 1
        fftSize = fftSize.coerceAtMost(4096)

        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        var windowEnergy = 0.0
        for (i in 0 until min(sampleCount, fftSize)) {
            val w = 0.5 * (1.0 - cos(2.0 * PI * i / (sampleCount - 1).coerceAtLeast(1)))
            windowEnergy += w * w
            real[i] = (uniform[i] - (intercept + slope * i)) * w
        }
        if (windowEnergy <= 1e-9) windowEnergy = 1.0

        fftRadix2(real, imag)

        val df = RESAMPLE_HZ / fftSize
        val halfN = fftSize / 2
        val psd = DoubleArray(halfN + 1)
        val scale = 2.0 / (RESAMPLE_HZ * windowEnergy)
        for (k in 0..halfN) {
            val magSq = real[k] * real[k] + imag[k] * imag[k]
            psd[k] = if (k == 0 || k == halfN) magSq * scale * 0.5 else magSq * scale
        }

        val vlf = integrateBand(psd, df, 0.0033, 0.04)
        val lf = integrateBand(psd, df, 0.04, 0.15)
        val hf = integrateBand(psd, df, 0.15, 0.40)
        val total = vlf + lf + hf

        val lfHf = if (hf > 1e-6) (lf / hf) else 0.0
        val lfPlusHf = (lf + hf).coerceAtLeast(1e-6)
        val lfNu = (lf / lfPlusHf * 100.0).coerceIn(0.0, 100.0)
        val hfNu = (hf / lfPlusHf * 100.0).coerceIn(0.0, 100.0)

        // ECG-Derived Respiration Rate (EDR): peak PSD inside respiratory band 0.12..0.45 Hz (7.2..27 br/min)
        var peakFreq = 0.23
        var peakVal = -1.0
        for (k in 1..halfN) {
            val freq = k * df
            if (freq in 0.12..0.45 && psd[k] > peakVal) {
                peakVal = psd[k]
                peakFreq = freq
            }
        }
        val edrBpm = (peakFreq * 60.0).coerceIn(6.0, 30.0)

        return HrvSpectralResult(
            vlfPowerMs2 = vlf.toFloat(),
            lfPowerMs2 = lf.toFloat(),
            hfPowerMs2 = hf.toFloat(),
            totalPowerMs2 = total.toFloat(),
            lfHfRatio = lfHf.toFloat(),
            lfNu = lfNu.toFloat(),
            hfNu = hfNu.toFloat(),
            edrBreathsPerMin = edrBpm.toFloat(),
            peakFrequencyHz = peakFreq.toFloat()
        )
    }

    /**
     * Computes RSA (Respiratory Sinus Arrhythmia) Coherence Score (0-100) for resonance breathing:
     * measures proportion of total spectral energy concentrated within ±0.03 Hz of target breathing frequency.
     */
    fun computeBreathingCoherence(rrMs: List<Double>, targetBreathsPerMin: Float = 6.0f): Int {
        val cleaned = filterArtifacts(rrMs).cleanedRrMs
        if (cleaned.size < 20) return 0
        val safeBpm = if (targetBreathsPerMin.isFinite()) targetBreathsPerMin else 6.0f
        val targetHz = (safeBpm / 60.0).coerceIn(0.05, 0.40)

        val timesSec = DoubleArray(cleaned.size)
        var tAcc = 0.0
        for (i in cleaned.indices) {
            timesSec[i] = tAcc
            tAcc += cleaned[i] / 1000.0
        }
        val totalSec = timesSec.last()
        if (totalSec < 12.0) return 0

        val sampleCount = (totalSec * RESAMPLE_HZ).toInt().coerceIn(32, 2048)
        val uniform = DoubleArray(sampleCount)
        var srcIdx = 0
        for (i in 0 until sampleCount) {
            val t = i / RESAMPLE_HZ
            while (srcIdx < timesSec.lastIndex - 1 && timesSec[srcIdx + 1] < t) srcIdx++
            val t0 = timesSec[srcIdx]
            val t1 = timesSec[srcIdx + 1]
            val frac = if (t1 > t0) ((t - t0) / (t1 - t0)).coerceIn(0.0, 1.0) else 0.0
            uniform[i] = cleaned[srcIdx] + frac * (cleaned[srcIdx + 1] - cleaned[srcIdx])
        }
        val meanY = uniform.average()
        var fftSize = 256
        while (fftSize < sampleCount) fftSize = fftSize shl 1
        val real = DoubleArray(fftSize)
        val imag = DoubleArray(fftSize)
        for (i in 0 until min(sampleCount, fftSize)) {
            val w = 0.5 * (1.0 - cos(2.0 * PI * i / (sampleCount - 1).coerceAtLeast(1)))
            real[i] = (uniform[i] - meanY) * w
        }
        fftRadix2(real, imag)

        val df = RESAMPLE_HZ / fftSize
        val halfN = fftSize / 2
        val psd = DoubleArray(halfN + 1) { k -> real[k] * real[k] + imag[k] * imag[k] }
        val targetBand = integrateBand(psd, df, (targetHz - 0.03).coerceAtLeast(0.03), targetHz + 0.03)
        val totalBand = integrateBand(psd, df, 0.03, 0.40).coerceAtLeast(1e-9)
        val ratio = (targetBand / totalBand).coerceIn(0.0, 1.0)
        // Map spectral concentration ratio (0.15..0.85 -> 0..100)
        return (((ratio - 0.12) / 0.70) * 100.0).roundToInt().coerceIn(0, 100)
    }

    /**
     * Evaluates an Orthostatic HRV Test (Supine baseline vs Standing response).
     */
    fun evaluateOrthostaticTest(
        supineResult: HrvAnalysisResult,
        standingResult: HrvAnalysisResult
    ): OrthostaticResult {
        val deltaHr = standingResult.meanHrBpm - supineResult.meanHrBpm
        val deltaLn = standingResult.lnRmssd - supineResult.lnRmssd
        val status = when {
            deltaHr >= 28f || deltaLn <= -1.2f -> "SYMPATHETIC_OVERREACH"
            deltaHr >= 18f || deltaLn <= -0.7f -> "MODERATE_FATIGUE"
            deltaHr <= 5f && supineResult.meanHrBpm < 50f -> "PARASYMPATHETIC_SATURATION"
            else -> "BALANCED_RECOVERY"
        }
        return OrthostaticResult(
            supineHrBpm = supineResult.meanHrBpm,
            standingHrBpm = standingResult.meanHrBpm,
            deltaHrBpm = deltaHr,
            supineRmssdMs = supineResult.rmssdMs,
            standingRmssdMs = standingResult.rmssdMs,
            deltaLnRmssd = deltaLn,
            statusLabel = status
        )
    }

    /**
     * Classifies short-term DFA-α1 into Rogers/Gronwald physiological intensity & autonomic fatigue zones:
     * >= 0.75 = Aerobic Base (below VT1/LT1), 0.50..0.75 = Threshold transition (VT1-VT2), < 0.50 = Anaerobic / High Fatigue.
     */
    fun classifyDfaAlpha1Zone(dfaAlpha1: Float): DfaAlpha1Zone = when {
        !dfaAlpha1.isFinite() -> DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2
        dfaAlpha1 >= 0.75f -> DfaAlpha1Zone.AEROBIC_BASE_Z1_Z2
        dfaAlpha1 >= 0.50f -> DfaAlpha1Zone.AEROBIC_THRESHOLD_VT1
        else -> DfaAlpha1Zone.ANAEROBIC_OR_FATIGUE
    }

    private fun medianOfSorted(sorted: List<Double>): Double {
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5
    }

    private fun integrateBand(psd: DoubleArray, df: Double, lowHz: Double, highHz: Double): Double {
        var area = 0.0
        for (k in 0 until psd.lastIndex) {
            val f0 = k * df
            val f1 = (k + 1) * df
            if (f1 <= lowHz || f0 >= highHz) continue
            val a = max(f0, lowHz)
            val b = min(f1, highHz)
            val width = (b - a).coerceAtLeast(0.0)
            if (width <= 0.0) continue
            val y0 = psd[k] + (psd[k + 1] - psd[k]) * ((a - f0) / df)
            val y1 = psd[k] + (psd[k + 1] - psd[k]) * ((b - f0) / df)
            area += 0.5 * (y0 + y1) * width
        }
        return area
    }

    /**
     * In-place iterative Cooley-Tukey Radix-2 Fast Fourier Transform.
     */
    internal fun fftRadix2(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2" }

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val angle = -2.0 * PI / len
            val wLenR = cos(angle)
            val wLenI = sin(angle)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                val half = len shr 1
                for (k in 0 until half) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + half] * wR - imag[i + k + half] * wI
                    val vI = real[i + k + half] * wI + imag[i + k + half] * wR
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + half] = uR - vR
                    imag[i + k + half] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
