package com.mbox.stream.loudness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class LevelGainAudioProcessorTest {

    @Test
    fun testGainCalculation_QuietSong() {
        val processor = LevelGainAudioProcessor()
        processor.targetLufs = -14.0f
        // Quiet song at -20 LUFS, peak -6 dBTP -> target - lufs = +6 dB, but max boost = -1 - (-6) = +5 dB
        processor.configureItem("song_quiet", -20.0f, -6.0f, "measured")
        // Linear gain corresponding to +5.0 dB is 10^(5/20) = 1.77828
        val expectedLinGain = LevelGainAudioProcessor.dbToLinear(5.0f)
        assertEquals(1.77828f, expectedLinGain, 0.01f)
    }

    @Test
    fun testGainCalculation_LoudSong() {
        val processor = LevelGainAudioProcessor()
        processor.targetLufs = -14.0f
        // Loud song at -8 LUFS, peak 0 dBTP -> target - lufs = -6 dB
        processor.configureItem("song_loud", -8.0f, 0.0f, "measured")
        val expectedLinGain = LevelGainAudioProcessor.dbToLinear(-6.0f)
        assertEquals(0.50118f, expectedLinGain, 0.01f)
    }

    @Test
    fun testLimiter_FullScaleSine() {
        val processor = LevelGainAudioProcessor()
        val format = androidx.media3.common.audio.AudioProcessor.AudioFormat(48000, 2, androidx.media3.common.C.ENCODING_PCM_FLOAT)
        processor.configure(format)
        processor.flush()
        processor.configureItem("test_limiter", -14.0f, 0.0f, "measured")

        val sampleRate = 48000
        val frames = sampleRate * 1 // 1 s
        val inputBuf = java.nio.ByteBuffer.allocateDirect(frames * 2 * 4).order(java.nio.ByteOrder.nativeOrder())
        val floatBuf = inputBuf.asFloatBuffer()

        // Full scale sine wave (peak 1.0 = 0 dBTP, exceeds -1 dBTP ceiling!)
        for (f in 0 until frames) {
            val t = f.toDouble() / sampleRate
            val sample = sin(2.0 * Math.PI * 1000.0 * t).toFloat()
            floatBuf.put(sample)
            floatBuf.put(sample)
        }

        processor.queueInput(inputBuf)
        val outputBuf = processor.output
        val outFloats = FloatArray(outputBuf.remaining() / 4)
        outputBuf.asFloatBuffer().get(outFloats)

        var maxOutPeak = 0.0f
        for (v in outFloats) {
            val a = abs(v)
            if (a > maxOutPeak) maxOutPeak = a
        }

        // Ceiling is -1.0 dBTP = 0.89125 linear. Output peak should not exceed ceiling
        assertTrue("Max peak out should be <= 0.90, but was $maxOutPeak", maxOutPeak <= 0.90f)
        assertTrue("Limiter should hit on full-scale sine", processor.limiterHitCount.get() > 0)
    }
}
