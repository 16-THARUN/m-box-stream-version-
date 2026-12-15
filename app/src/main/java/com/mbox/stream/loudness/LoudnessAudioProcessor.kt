package com.mbox.stream.loudness

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ConcurrentAudioRingBuffer(val capacity: Int = 192000) {
    private val buffer = FloatArray(capacity)
    private var writeHead = 0L
    private var readHead = 0L

    @Synchronized
    fun write(src: FloatArray, offset: Int, count: Int): Int {
        val available = capacity - (writeHead - readHead).toInt()
        val toWrite = minOf(count, available)
        if (toWrite <= 0) return 0

        val wPos = (writeHead % capacity).toInt()
        val firstPart = minOf(toWrite, capacity - wPos)
        System.arraycopy(src, offset, buffer, wPos, firstPart)
        if (toWrite > firstPart) {
            System.arraycopy(src, offset + firstPart, buffer, 0, toWrite - firstPart)
        }
        writeHead += toWrite
        return toWrite
    }

    @Synchronized
    fun read(dst: FloatArray, offset: Int, count: Int): Int {
        val available = (writeHead - readHead).toInt()
        val toRead = minOf(count, available)
        if (toRead <= 0) return 0

        val rPos = (readHead % capacity).toInt()
        val firstPart = minOf(toRead, capacity - rPos)
        System.arraycopy(buffer, rPos, dst, offset, firstPart)
        if (toRead > firstPart) {
            System.arraycopy(buffer, 0, dst, offset + firstPart, toRead - firstPart)
        }
        readHead += toRead
        return toRead
    }

    @Synchronized
    fun availableToRead(): Int = (writeHead - readHead).toInt()

    @Synchronized
    fun clear() {
        writeHead = 0L
        readHead = 0L
    }
}

@OptIn(UnstableApi::class)
class LoudnessAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var privateMeter: LoudnessMeter? = null

    val meter: LoudnessMeter?
        get() = privateMeter

    private val ringBuffer = ConcurrentAudioRingBuffer(192000)
    private val tempThreadBuffer = FloatArray(16384)
    private val drainBuffer = FloatArray(4096)

    private val backgroundExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LoudnessMeterThread").apply { isDaemon = true }
    }

    private val isDraining = AtomicBoolean(false)
    private var droppedSamplesCount = 0L

    private fun safeLogW(tag: String, msg: String) {
        try {
            Log.w(tag, msg)
        } catch (_: Throwable) {
            println("[$tag] $msg")
        }
    }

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
        }
        ringBuffer.clear()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val currentMeter = privateMeter ?: return
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val remaining = limit - position
        if (remaining <= 0) return

        val duplicate = inputBuffer.duplicate().order(ByteOrder.nativeOrder())

        val sampleCount: Int = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val count = remaining / 2
                val shortBuf = duplicate.asShortBuffer()
                val batch = minOf(count, tempThreadBuffer.size)
                for (i in 0 until batch) {
                    tempThreadBuffer[i] = shortBuf.get() / 32768.0f
                }
                batch
            }
            C.ENCODING_PCM_FLOAT -> {
                val count = remaining / 4
                val batch = minOf(count, tempThreadBuffer.size)
                duplicate.asFloatBuffer().get(tempThreadBuffer, 0, batch)
                batch
            }
            C.ENCODING_PCM_24BIT -> {
                val count = remaining / 3
                val batch = minOf(count, tempThreadBuffer.size)
                for (i in 0 until batch) {
                    val b0 = duplicate.get().toInt() and 0xFF
                    val b1 = duplicate.get().toInt() and 0xFF
                    val b2 = duplicate.get().toInt()
                    val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                    tempThreadBuffer[i] = sample24 / 8388608.0f
                }
                batch
            }
            C.ENCODING_PCM_32BIT -> {
                val count = remaining / 4
                val batch = minOf(count, tempThreadBuffer.size)
                val intBuf = duplicate.asIntBuffer()
                for (i in 0 until batch) {
                    tempThreadBuffer[i] = intBuf.get() / 2147483648.0f
                }
                batch
            }
            else -> 0
        }

        if (sampleCount > 0) {
            val written = ringBuffer.write(tempThreadBuffer, 0, sampleCount)
            if (written < sampleCount) {
                droppedSamplesCount += (sampleCount - written)
                safeLogW("MBoxStream", "MBoxStream level ring full, dropped ${sampleCount - written} samples")
            }
            triggerBackgroundDrain(currentMeter)
        }

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.put(inputBuffer.duplicate())
        inputBuffer.position(limit)
        outputBuffer.flip()
    }

    private fun triggerBackgroundDrain(meter: LoudnessMeter) {
        if (isDraining.compareAndSet(false, true)) {
            backgroundExecutor.execute {
                try {
                    while (ringBuffer.availableToRead() > 0) {
                        val readCount = ringBuffer.read(drainBuffer, 0, drainBuffer.size)
                        if (readCount > 0) {
                            meter.process(drainBuffer, 0, readCount)
                        }
                    }
                } finally {
                    isDraining.set(false)
                    if (ringBuffer.availableToRead() > 0) {
                        triggerBackgroundDrain(meter)
                    }
                }
            }
        }
    }

    override fun onFlush() {
        super.onFlush()
        // DO NOT reset meter on flush (pause, seek, speed change)
    }

    override fun onReset() {
        super.onReset()
        // Meter reset is managed when a new media item is configured
    }
}
