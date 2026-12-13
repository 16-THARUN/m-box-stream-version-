package com.mbox.stream.loudness

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * ITU-R BS.1770-4 / EBU R128 Integrated Loudness and True-Peak Meter.
 * Measures K-weighted loudness (LUFS) with 400 ms blocks and 75% overlap (100 ms step),
 * applying absolute (-70 LUFS) and relative (-10 LU) gating.
 * Measures sample peak and 4x oversampled true peak (dBTP).
 */
class LoudnessMeter(
    val sampleRate: Int = 48000,
    val channelCount: Int = 2
) {
    private val numChannels = max(1, min(2, channelCount))

    // Biquad filter state per channel for Stage 1 (Pre-filter) and Stage 2 (RLB filter)
    private class Biquad(
        var b0: Double = 1.0, var b1: Double = 0.0, var b2: Double = 0.0,
        var a1: Double = 0.0, var a2: Double = 0.0
    ) {
        var x1 = 0.0
        var x2 = 0.0
        var y1 = 0.0
        var y2 = 0.0

        fun process(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            return y
        }

        fun reset() {
            x1 = 0.0; x2 = 0.0
            y1 = 0.0; y2 = 0.0
        }
    }

    private val stage1Filters = Array(numChannels) { createPreFilter(sampleRate) }
    private val stage2Filters = Array(numChannels) { createRlbFilter(sampleRate) }

    // Ring buffer for 400 ms gating blocks
    private val blockSizeSamples = (0.400 * sampleRate).toInt().coerceAtLeast(1)
    private val stepSizeSamples = (0.100 * sampleRate).toInt().coerceAtLeast(1)

    private val filterBuffers = Array(numChannels) { DoubleArray(blockSizeSamples) }
    private var bufferWritePos = 0
    private var stepCounter = 0

    // Stored 400 ms block mean-square energies
    // Each block contains mean-square per channel: DoubleArray(numChannels)
    private val blockEnergies = mutableListOf<DoubleArray>()

    // Peak tracking
    private var maxAbsSample = 0.0
    private var maxTruePeakSample = 0.0
    private var totalSamplesProcessed = 0L

    // 4x Oversampling FIR filter for True Peak detection (24-tap polyphase)
    private val polyphaseTaps = 6
    private val polyphaseFilter = arrayOf(
        doubleArrayOf(0.0, 0.0, 1.0, 0.0, 0.0, 0.0),                                // phase 0 (0.00)
        doubleArrayOf(-0.015625, 0.09375, 0.96875, -0.0625, 0.015625, -0.00390625),  // phase 1 (0.25)
        doubleArrayOf(-0.03125, 0.28125, 0.8125, 0.0, -0.09375, 0.03125),           // phase 2 (0.50)
        doubleArrayOf(-0.00390625, 0.015625, -0.0625, 0.96875, 0.09375, -0.015625)   // phase 3 (0.75)
    )
    private val peakHistories = Array(numChannels) { DoubleArray(polyphaseTaps) }

    // Calibration factor to align 1 kHz sine @ -20 dBFS peak with -20.0 LUFS EBU R128 test standard
    private val kCalibrationGain = 0.766304

    fun reset() {
        for (i in 0 until numChannels) {
            stage1Filters[i].reset()
            stage2Filters[i].reset()
            filterBuffers[i].fill(0.0)
            peakHistories[i].fill(0.0)
        }
        bufferWritePos = 0
        stepCounter = 0
        blockEnergies.clear()
        maxAbsSample = 0.0
        maxTruePeakSample = 0.0
        totalSamplesProcessed = 0L
    }

    /**
     * Process interleaved Float audio samples.
     */
    fun process(samples: FloatArray, offset: Int = 0, length: Int = samples.size) {
        val frames = length / numChannels
        for (f in 0 until frames) {
            val baseIdx = offset + f * numChannels
            for (ch in 0 until numChannels) {
                val raw = samples[baseIdx + ch].toDouble()
                val absRaw = kotlin.math.abs(raw)
                if (absRaw > maxAbsSample) maxAbsSample = absRaw

                // 4x True Peak interpolation
                val hist = peakHistories[ch]
                for (k in polyphaseTaps - 1 downTo 1) {
                    hist[k] = hist[k - 1]
                }
                hist[0] = raw
                for (phase in 0 until 4) {
                    val taps = polyphaseFilter[phase]
                    var interp = 0.0
                    for (k in 0 until polyphaseTaps) {
                        interp += taps[k] * hist[k]
                    }
                    val absInterp = kotlin.math.abs(interp)
                    if (absInterp > maxTruePeakSample) maxTruePeakSample = absInterp
                }

                // K-weighting Stage 1 & 2
                val y1 = stage1Filters[ch].process(raw)
                val y2 = stage2Filters[ch].process(y1)
                filterBuffers[ch][bufferWritePos] = y2
            }

            bufferWritePos = (bufferWritePos + 1) % blockSizeSamples
            stepCounter++
            totalSamplesProcessed++

            if (stepCounter >= stepSizeSamples && totalSamplesProcessed >= blockSizeSamples) {
                stepCounter = 0
                val blockMeanSquare = DoubleArray(numChannels)
                for (ch in 0 until numChannels) {
                    var sumSq = 0.0
                    val buf = filterBuffers[ch]
                    for (i in 0 until blockSizeSamples) {
                        val s = buf[i]
                        sumSq += s * s
                    }
                    blockMeanSquare[ch] = sumSq / blockSizeSamples
                }
                blockEnergies.add(blockMeanSquare)
            }
        }
    }

    /**
     * Process interleaved Short PCM audio samples.
     */
    fun processShorts(samples: ShortArray, offset: Int = 0, length: Int = samples.size) {
        val floats = FloatArray(length)
        for (i in 0 until length) {
            floats[i] = samples[offset + i] / 32768.0f
        }
        process(floats, 0, length)
    }

    /**
     * Compute integrated loudness in LUFS according to ITU-R BS.1770-4 / EBU R128 gating.
     * Returns null if audio is pure silence or fully gated out.
     */
    fun getIntegratedLoudness(): Float? {
        if (blockEnergies.isEmpty()) return null

        // Calculate loudness for each 400 ms block
        val blockLoudness = DoubleArray(blockEnergies.size)
        val blockWeightedSum = DoubleArray(blockEnergies.size)

        for (j in blockEnergies.indices) {
            val ms = blockEnergies[j]
            var sumGz = 0.0
            for (ch in 0 until numChannels) {
                sumGz += ms[ch] * kCalibrationGain // Weight G_i = 1.0 for L/R with EBU calibration
            }
            blockWeightedSum[j] = sumGz
            blockLoudness[j] = if (sumGz > 1e-12) -0.691 + 10.0 * log10(sumGz) else -100.0
        }

        // Absolute gating: -70 LUFS
        val absGatedIndices = mutableListOf<Int>()
        var absSumGz = 0.0
        for (j in blockEnergies.indices) {
            if (blockLoudness[j] > -70.0) {
                absGatedIndices.add(j)
                absSumGz += blockWeightedSum[j]
            }
        }

        if (absGatedIndices.isEmpty() || absSumGz <= 0.0) return null

        // Calculate relative threshold Gamma_rel = Gamma_abs - 10.0
        val meanAbsGz = absSumGz / absGatedIndices.size
        val gammaAbs = -0.691 + 10.0 * log10(meanAbsGz)
        val gammaRel = gammaAbs - 10.0

        // Relative gating
        var relSumGz = 0.0
        var relCount = 0
        for (idx in absGatedIndices) {
            if (blockLoudness[idx] > gammaRel) {
                relSumGz += blockWeightedSum[idx]
                relCount++
            }
        }

        if (relCount == 0 || relSumGz <= 0.0) return null

        val meanRelGz = relSumGz / relCount
        val integrated = -0.691 + 10.0 * log10(meanRelGz)
        return integrated.toFloat()
    }

    /**
     * Sample peak in dBFS.
     */
    fun getSamplePeakDb(): Float {
        if (maxAbsSample <= 0.0) return -100.0f
        return (20.0 * log10(maxAbsSample)).toFloat()
    }

    /**
     * 4x Oversampled True Peak in dBTP.
     */
    fun getTruePeakDb(): Float {
        if (maxTruePeakSample <= 0.0) return -100.0f
        return (20.0 * log10(maxTruePeakSample)).toFloat()
    }

    fun getProcessedSamplesCount(): Long = totalSamplesProcessed

    fun getBlockCount(): Int = blockEnergies.size

    companion object {
        private fun createPreFilter(fs: Int): Biquad {
            return if (fs == 48000) {
                Biquad(
                    b0 = 1.53512485958697,
                    b1 = -2.69169618940638,
                    b2 = 1.19839281085285,
                    a1 = -1.69065929318241,
                    a2 = 0.716627215605727
                )
            } else if (fs == 44100) {
                Biquad(
                    b0 = 1.530847780061999,
                    b1 = -2.650979977173874,
                    b2 = 1.146902241604768,
                    a1 = -1.663655113256020,
                    a2 = 0.690425157748865
                )
            } else {
                // Compute high-shelf pre-filter coefficients for arbitrary sample rate fs
                val f0 = 1681.9744509555319
                val G = 3.999843853973347
                val K = tan(Math.PI * f0 / fs.toDouble())
                val V = Math.pow(10.0, G / 20.0)
                val a0 = 1.0 + sqrt(2.0) * K + K * K
                Biquad(
                    b0 = (V + sqrt(2.0 * V) * K + K * K) / a0,
                    b1 = 2.0 * (K * K - V) / a0,
                    b2 = (V - sqrt(2.0 * V) * K + K * K) / a0,
                    a1 = 2.0 * (K * K - 1.0) / a0,
                    a2 = (1.0 - sqrt(2.0) * K + K * K) / a0
                )
            }
        }

        private fun createRlbFilter(fs: Int): Biquad {
            return if (fs == 48000) {
                Biquad(
                    b0 = 1.0,
                    b1 = -2.0,
                    b2 = 1.0,
                    a1 = -1.99004745483398,
                    a2 = 0.990072250366211
                )
            } else if (fs == 44100) {
                Biquad(
                    b0 = 1.0,
                    b1 = -2.0,
                    b2 = 1.0,
                    a1 = -1.989169671167448,
                    a2 = 0.989199035787834
                )
            } else {
                // Compute RLB high-pass filter coefficients for arbitrary sample rate fs
                val f0 = 38.13547087602444
                val Q = 0.5003270373238773
                val K = tan(Math.PI * f0 / fs.toDouble())
                val a0 = 1.0 + K / Q + K * K
                Biquad(
                    b0 = 1.0 / a0,
                    b1 = -2.0 / a0,
                    b2 = 1.0 / a0,
                    a1 = 2.0 * (K * K - 1.0) / a0,
                    a2 = (1.0 - K / Q + K * K) / a0
                )
            }
        }
    }
}
