package com.mbox.stream.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.mbox.stream.loudness.LevelGainAudioProcessor
import com.mbox.stream.loudness.LoudnessAudioProcessor
import com.mediaplayer.service.BiquadBandSpec
import com.mediaplayer.service.BiquadEqAudioProcessor
import com.mediaplayer.service.BiquadFilterType
import com.mediaplayer.util.PcmAnalysisAudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class AudioProcessorsBufferTest {

    @Test
    fun testAllProcessorsWithDirectBuffer() {
        val sampleRate = 48000
        val channelCount = 2
        val frames = 4800
        val bytesPerFrame = channelCount * 2 // 16-bit stereo = 4 bytes/frame
        val bufferSize = frames * bytesPerFrame

        val format16Bit = AudioProcessor.AudioFormat(sampleRate, channelCount, C.ENCODING_PCM_16BIT)

        // Generate deterministic 16-bit stereo test PCM
        val inputBuffer = ByteBuffer.allocateDirect(bufferSize).order(ByteOrder.nativeOrder())
        val shortBuf = inputBuffer.asShortBuffer()
        for (i in 0 until frames * channelCount) {
            shortBuf.put((i % 1000 * 30).toShort())
        }

        val passThroughProcessors = listOf(
            LoudnessAudioProcessor(),
            PcmAnalysisAudioProcessor()
        )

        for (proc in passThroughProcessors) {
            proc.configure(format16Bit)
            proc.flush()

            val testBuf = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
            val initialLimit = testBuf.limit()

            proc.queueInput(testBuf)
            val output = proc.output

            assertEquals("Input position should reach limit for ${proc.javaClass.simpleName}", initialLimit, testBuf.position())
            assertEquals("Output remaining should equal input size for ${proc.javaClass.simpleName}", bufferSize, output.remaining())

            val originalShorts = ShortArray(frames * channelCount)
            inputBuffer.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(originalShorts)

            val outputShorts = ShortArray(frames * channelCount)
            output.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(outputShorts)

            for (k in originalShorts.indices) {
                assertEquals("Sample $k should match for ${proc.javaClass.simpleName}", originalShorts[k], outputShorts[k])
            }
        }

        // Test LevelGainAudioProcessor (look-ahead limiter)
        val levelProc = LevelGainAudioProcessor()
        levelProc.configure(format16Bit)
        levelProc.flush()

        val testBuf = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val initialLimit = testBuf.limit()

        levelProc.queueInput(testBuf)
        val output = levelProc.output

        assertEquals("Input position should reach limit for LevelGainAudioProcessor", initialLimit, testBuf.position())
        assertEquals("Output remaining should equal input size for LevelGainAudioProcessor", bufferSize, output.remaining())

        // Ensure non-zero audio output after 5 ms lookahead buffer
        val levelShorts = ShortArray(frames * channelCount)
        output.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer().get(levelShorts)
        var nonZeroCount = 0
        for (s in levelShorts) {
            if (s != 0.toShort()) nonZeroCount++
        }
        assertTrue("LevelGainAudioProcessor should output audio samples after lookahead", nonZeroCount > 0)
    }

    @Test
    fun testBiquadEqProcessor_OffIsInactive() {
        val format16Bit = AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT)
        val eq = BiquadEqAudioProcessor()

        val configuredFormat = eq.configure(format16Bit)
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, configuredFormat)
        assertFalse(eq.isActive)
    }

    @Test
    fun testBiquadEqProcessor_ActiveWhenEnabled() {
        val format16Bit = AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT)
        val eq = BiquadEqAudioProcessor()

        eq.configureFilterCascade(
            enabled = true,
            preampGainDb = 2.0f,
            preventClippingEnabled = true,
            bandSpecs = listOf(
                BiquadBandSpec(
                    type = BiquadFilterType.PEAKING_EQ,
                    frequencyHz = 1000f,
                    gainDb = 3.0f,
                    q = 1.0f
                )
            )
        )

        val configuredFormat = eq.configure(format16Bit)
        assertEquals(format16Bit, configuredFormat)
        assertTrue(eq.isActive)

        val bufferSize = 4800 * 4
        val inputBuffer = ByteBuffer.allocateDirect(bufferSize).order(ByteOrder.nativeOrder())
        val shortBuf = inputBuffer.asShortBuffer()
        for (i in 0 until 4800 * 2) {
            shortBuf.put((i % 500 * 20).toShort())
        }

        eq.queueInput(inputBuffer)
        val output = eq.output

        assertEquals(bufferSize, output.remaining())
    }
}
