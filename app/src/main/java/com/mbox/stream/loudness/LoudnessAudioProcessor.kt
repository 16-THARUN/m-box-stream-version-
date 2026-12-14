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
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT &&
            encoding != C.ENCODING_PCM_FLOAT &&
            encoding != C.ENCODING_PCM_24BIT &&
            encoding != C.ENCODING_PCM_32BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val sampleRate = inputAudioFormat.sampleRate
        val channelCount = inputAudioFormat.channelCount
        if (sampleRate <= 0 || channelCount <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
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

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val shortCount = remaining / 2
                val shorts = ShortArray(shortCount)
                duplicate.asShortBuffer().get(shorts)
                currentMeter.processShorts(shorts, 0, shortCount)
            }
            C.ENCODING_PCM_FLOAT -> {
                val floatCount = remaining / 4
                val floats = FloatArray(floatCount)
                duplicate.asFloatBuffer().get(floats)
                currentMeter.process(floats, 0, floatCount)
            }
            C.ENCODING_PCM_24BIT -> {
                val sampleCount = remaining / 3
                val floats = FloatArray(sampleCount)
                for (i in 0 until sampleCount) {
                    val b0 = duplicate.get().toInt() and 0xFF
                    val b1 = duplicate.get().toInt() and 0xFF
                    val b2 = duplicate.get().toInt()
                    val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                    floats[i] = sample24 / 8388608.0f
                }
                currentMeter.process(floats, 0, sampleCount)
            }
            C.ENCODING_PCM_32BIT -> {
                val intCount = remaining / 4
                val floats = FloatArray(intCount)
                val intBuf = duplicate.asIntBuffer()
                for (i in 0 until intCount) {
                    floats[i] = intBuf.get() / 2147483648.0f
                }
                currentMeter.process(floats, 0, intCount)
            }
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
