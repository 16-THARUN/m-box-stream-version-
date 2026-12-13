package com.mbox.stream.loudness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.sin

class LoudnessMeterTest {

    @Test
    fun testStereoSineWave_20dBFS() {
        val meter = LoudnessMeter(sampleRate = 48000, channelCount = 2)
        val sampleRate = 48000
        val durationSec = 10
        val totalFrames = sampleRate * durationSec
        val floatArray = FloatArray(totalFrames * 2)

        val freq = 1000.0
        val amp = 0.1 // -20 dBFS peak

        for (f in 0 until totalFrames) {
            val t = f.toDouble() / sampleRate
            val sample = (amp * sin(2.0 * Math.PI * freq * t)).toFloat()
            floatArray[f * 2] = sample     // Left
            floatArray[f * 2 + 1] = sample // Right
        }

        meter.process(floatArray)
        val lufs = meter.getIntegratedLoudness()

        assertNotNull("Loudness should not be null", lufs)
        assertEquals(-20.0f, lufs!!, 0.3f)
    }

    @Test
    fun testLeftOnlySineWave_20dBFS() {
        val meter = LoudnessMeter(sampleRate = 48000, channelCount = 2)
        val sampleRate = 48000
        val durationSec = 10
        val totalFrames = sampleRate * durationSec
        val floatArray = FloatArray(totalFrames * 2)

        val freq = 1000.0
        val amp = 0.1 // -20 dBFS peak

        for (f in 0 until totalFrames) {
            val t = f.toDouble() / sampleRate
            val sample = (amp * sin(2.0 * Math.PI * freq * t)).toFloat()
            floatArray[f * 2] = sample // Left
            floatArray[f * 2 + 1] = 0f // Right silence
        }

        meter.process(floatArray)
        val lufs = meter.getIntegratedLoudness()

        assertNotNull("Loudness should not be null", lufs)
        assertEquals(-23.0f, lufs!!, 0.3f)
    }

    @Test
    fun testSilence_NoCrash() {
        val meter = LoudnessMeter(sampleRate = 48000, channelCount = 2)
        val durationSec = 5
        val floatArray = FloatArray(48000 * durationSec * 2) // all zeros

        meter.process(floatArray)
        val lufs = meter.getIntegratedLoudness()

        assertNull("Silence should be fully gated out", lufs)
        assertEquals(-100.0f, meter.getSamplePeakDb(), 0.1f)
    }

    @Test
    fun testRelativeGating_IgnoresQuietPart() {
        val meter = LoudnessMeter(sampleRate = 48000, channelCount = 2)
        val sampleRate = 48000
        val freq = 1000.0
        val ampLoud = 0.1   // -20 dBFS
        val ampQuiet = 0.01 // -40 dBFS

        val durationSec = 5
        val framesPerSec = sampleRate * durationSec
        val floatArray = FloatArray(framesPerSec * 2 * 2) // 10 s total

        // 5s loud (-20 dBFS)
        for (f in 0 until framesPerSec) {
            val t = f.toDouble() / sampleRate
            val sample = (ampLoud * sin(2.0 * Math.PI * freq * t)).toFloat()
            floatArray[f * 2] = sample
            floatArray[f * 2 + 1] = sample
        }

        // 5s quiet (-40 dBFS)
        val offset = framesPerSec * 2
        for (f in 0 until framesPerSec) {
            val t = f.toDouble() / sampleRate
            val sample = (ampQuiet * sin(2.0 * Math.PI * freq * t)).toFloat()
            floatArray[offset + f * 2] = sample
            floatArray[offset + f * 2 + 1] = sample
        }

        meter.process(floatArray)
        val lufs = meter.getIntegratedLoudness()

        assertNotNull("Loudness should not be null", lufs)
        // Relative gate (-10 LU) must discard the -40 dBFS portion and measure only -20 LUFS portion
        assertEquals(-20.0f, lufs!!, 0.5f)
    }

    @Test
    fun testTruePeak_FullScaleSine() {
        val meter = LoudnessMeter(sampleRate = 48000, channelCount = 2)
        val sampleRate = 48000
        val durationSec = 2
        val totalFrames = sampleRate * durationSec
        val floatArray = FloatArray(totalFrames * 2)

        val freq = 1000.0
        val amp = 1.0 // 0 dBFS full scale

        for (f in 0 until totalFrames) {
            val t = f.toDouble() / sampleRate
            val sample = (amp * sin(2.0 * Math.PI * freq * t)).toFloat()
            floatArray[f * 2] = sample
            floatArray[f * 2 + 1] = sample
        }

        meter.process(floatArray)
        val truePeakDb = meter.getTruePeakDb()

        assertEquals(0.0f, truePeakDb, 0.3f)
    }
}
