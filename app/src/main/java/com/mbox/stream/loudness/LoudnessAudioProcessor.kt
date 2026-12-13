package com.mbox.stream.loudness

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
class LoudnessAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var privateMeter: LoudnessMeter? = null

    val meter: LoudnessMeter?
        get() = privateMeter

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val sampleRate = inputAudioFormat.sampleRate
        val channelCount = inputAudioFormat.channelCount
        if (privateMeter == null || privateMeter?.sampleRate != sampleRate || privateMeter?.channelCount != channelCount) {
            privateMeter = LoudnessMeter(sampleRate = sampleRate, channelCount = channelCount)
        } else {
            privateMeter?.reset()
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val currentMeter = privateMeter ?: return
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val remaining = limit - position
        if (remaining <= 0) return

        val duplicate = inputBuffer.duplicate().order(ByteOrder.nativeOrder())

        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            val shortCount = remaining / 2
            val shorts = ShortArray(shortCount)
            duplicate.asShortBuffer().get(shorts)
            currentMeter.processShorts(shorts, 0, shortCount)
        } else if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            val floatCount = remaining / 4
            val floats = FloatArray(floatCount)
            duplicate.asFloatBuffer().get(floats)
            currentMeter.process(floats, 0, floatCount)
        }

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.put(inputBuffer)
        outputBuffer.flip()
    }

    override fun onFlush() {
        super.onFlush()
        privateMeter?.reset()
    }

    override fun onReset() {
        super.onReset()
        privateMeter?.reset()
    }
}
