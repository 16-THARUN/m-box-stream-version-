package com.mbox.stream.loudness

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class LoudnessPerformanceTest {

    @Test
    fun testPerformance_60SecondsAudio_Under1500ms() {
        val sampleRate = 48000
        val channelCount = 2
        val seconds = 60
        val totalFrames = sampleRate * seconds
        val bytesPerFrame = channelCount * 2
        val totalBytes = totalFrames * bytesPerFrame

        val format16Bit = AudioProcessor.AudioFormat(sampleRate, channelCount, C.ENCODING_PCM_16BIT)

        val loudnessProc = LoudnessAudioProcessor()
        val levelProc = LevelGainAudioProcessor()

        loudnessProc.configure(format16Bit)
        loudnessProc.flush()

        levelProc.configure(format16Bit)
        levelProc.flush()
        levelProc.configureItem("perf_test_song", -18.0f, -2.0f, "measured")

        val chunkSize = 4096 * bytesPerFrame
        val inputBuffer = ByteBuffer.allocateDirect(chunkSize).order(ByteOrder.nativeOrder())
        val shortBuf = inputBuffer.asShortBuffer()
        for (i in 0 until chunkSize / 2) {
            shortBuf.put((i % 1000 * 20).toShort())
        }

        val startTimeNanos = System.nanoTime()

        var processedBytes = 0
        while (processedBytes < totalBytes) {
            val toWrite = minOf(chunkSize, totalBytes - processedBytes)
            inputBuffer.clear()
            inputBuffer.limit(toWrite)
            inputBuffer.position(0)

            loudnessProc.queueInput(inputBuffer.duplicate())
            val out1 = loudnessProc.output
            out1.position(0)

            levelProc.queueInput(out1)

            processedBytes += toWrite
        }

        val elapsedMs = (System.nanoTime() - startTimeNanos) / 1_000_000L
        println("Loudness Performance Benchmark: Processed 60s of 48kHz audio in ${elapsedMs} ms")

        assertTrue("60s audio benchmark should finish in < 1500 ms, but took ${elapsedMs} ms", elapsedMs < 1500L)
    }
}
