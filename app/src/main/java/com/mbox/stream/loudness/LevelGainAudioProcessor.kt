package com.mbox.stream.loudness

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.mbox.stream.BuildConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

@OptIn(UnstableApi::class)
class LevelGainAudioProcessor : BaseAudioProcessor() {

    @Volatile var targetLufs: Float = -14.0f
        set(value) {
            field = value
            updateTargetGain()
        }

    @Volatile var currentItem: String = ""

    private var storedLufs: Float? = null
    private var storedTruePeakDb: Float? = null
    private var loudnessSource: String = "unknown"

    private var activeGainDb: Float = 0.0f
    private var targetGainDb: Float = 0.0f
    private var currentLinearGain: Float = 1.0f

    // Running estimate tracking
    private var isUsingRunningEstimate = false

    // Limiter state
    private var sampleRate: Int = 48000
    private var channelCount: Int = 2
    private var lookaheadBuffer: FloatArray = FloatArray(0)
    private var lookaheadPos: Int = 0
    private var lookaheadFilled: Boolean = false
    private var limiterGainEnvelope: Float = 1.0f
    val limiterHitCount = AtomicInteger(0)

    // O(1) Block running max peak detector for limiter
    private val blockMax = FloatArray(4)
    private var currentBlockMax = 0f
    private var overallLookaheadMax = 0f
    private var blockSubPos = 0
    private var blockIdx = 0

    fun configureItem(
        itemId: String,
        lufs: Float?,
        truePeakDb: Float?,
        source: String = "unknown"
    ) {
        val prevItem = currentItem
        if (prevItem.isNotBlank() && prevItem != itemId) {
            logLimiterHitsAtEnd(prevItem)
        }

        currentItem = itemId
        storedLufs = lufs
        storedTruePeakDb = truePeakDb
        loudnessSource = source
        isUsingRunningEstimate = false
        limiterHitCount.set(0)

        updateTargetGain(instant = true)
        logSongStart()
    }

    private fun updateTargetGain(instant: Boolean = false) {
        val lufs = storedLufs
        val tp = storedTruePeakDb ?: 0.0f

        val rawGain: Float
        if (lufs != null) {
            rawGain = (targetLufs - lufs).coerceIn(-12.0f, 6.0f)
        } else {
            rawGain = 0.0f
        }

        val maxAllowedBoost = (-1.0f - tp).coerceAtLeast(0.0f)
        val finalGain: Float
        if (rawGain > 0f) {
            finalGain = min(rawGain, maxAllowedBoost)
        } else {
            finalGain = rawGain
        }

        targetGainDb = finalGain
        if (instant) {
            activeGainDb = targetGainDb
            currentLinearGain = dbToLinear(activeGainDb)
        }
    }

    fun updateRunningEstimate(meterLufs: Float, meterTruePeak: Float, blockCount: Int) {
        val isFirst = (storedLufs == null)
        storedLufs = meterLufs
        storedTruePeakDb = meterTruePeak
        if (isFirst) {
            loudnessSource = "measured_estimate"
            isUsingRunningEstimate = true
        }
        updateTargetGain(instant = false)

        safeLogI(
            "MBoxStream",
            String.format(
                Locale.US,
                "MBoxStream level estimate item=%s lufs=%.1f blocks=%d gain=%.1fdB",
                currentItem,
                meterLufs,
                blockCount,
                targetGainDb
            )
        )
    }

    private fun safeLogI(tag: String, msg: String) {
        if (BuildConfig.DEBUG) {
            try {
                Log.i(tag, msg)
            } catch (_: Throwable) {
                println("[$tag] $msg")
            }
        }
    }

    private fun logSongStart() {
        val lufsStr = if (storedLufs != null) String.format(Locale.US, "%.1f", storedLufs) else "?"
        val tpStr = if (storedTruePeakDb != null) String.format(Locale.US, "%.1f", storedTruePeakDb) else "?"

        safeLogI(
            "MBoxStream",
            String.format(
                Locale.US,
                "MBoxStream level item=%s lufs=%s tp=%s source=%s gain=%.1fdB target=%.1f",
                currentItem,
                lufsStr,
                tpStr,
                loudnessSource,
                targetGainDb,
                targetLufs
            )
        )
    }

    private fun logLimiterHitsAtEnd(itemId: String) {
        val hits = limiterHitCount.get()
        safeLogI("MBoxStream", "MBoxStream level limiter hits=$hits item=$itemId")
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT &&
            encoding != C.ENCODING_PCM_FLOAT &&
            encoding != C.ENCODING_PCM_24BIT &&
            encoding != C.ENCODING_PCM_32BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount

        // 5 ms lookahead buffer
        val lookaheadFrames = (0.005f * sampleRate).toInt().coerceAtLeast(1)
        lookaheadBuffer = FloatArray(lookaheadFrames * channelCount)
        lookaheadPos = 0
        lookaheadFilled = false
        limiterGainEnvelope = 1.0f
        blockMax.fill(0f)
        currentBlockMax = 0f
        overallLookaheadMax = 0f
        blockSubPos = 0
        blockIdx = 0

        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val remaining = limit - position
        if (remaining <= 0) return

        val bytesPerSample = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            else -> 4
        }
        val frames = remaining / (channelCount * bytesPerSample)
        if (frames <= 0) return

        val duplicate = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val inputFloats = FloatArray(frames * channelCount)

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val shortBuf = duplicate.asShortBuffer()
                for (i in inputFloats.indices) {
                    inputFloats[i] = shortBuf.get() / 32768.0f
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                duplicate.asFloatBuffer().get(inputFloats)
            }
            C.ENCODING_PCM_24BIT -> {
                for (i in inputFloats.indices) {
                    val b0 = duplicate.get().toInt() and 0xFF
                    val b1 = duplicate.get().toInt() and 0xFF
                    val b2 = duplicate.get().toInt()
                    val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                    inputFloats[i] = sample24 / 8388608.0f
                }
            }
            C.ENCODING_PCM_32BIT -> {
                val intBuf = duplicate.asIntBuffer()
                for (i in inputFloats.indices) {
                    inputFloats[i] = intBuf.get() / 2147483648.0f
                }
            }
        }

        // Apply 300 ms gain ramp & safety limiter
        val rampSamples = (0.300f * sampleRate).toInt().coerceAtLeast(1)
        val targetLinGain = dbToLinear(targetGainDb)
        val gainStepPerSample = (targetLinGain - currentLinearGain) / rampSamples

        val lookaheadFrames = (0.005f * sampleRate).toInt().coerceAtLeast(1)
        if (lookaheadBuffer.size != lookaheadFrames * channelCount) {
            lookaheadBuffer = FloatArray(lookaheadFrames * channelCount)
            lookaheadPos = 0
            lookaheadFilled = false
            blockMax.fill(0f)
        }

        val blockSize = (lookaheadFrames / 4).coerceAtLeast(1)
        val ceilingLinear = dbToLinear(-1.0f) // -1.0 dBTP ceiling
        val releaseCoeff = (-1.0f / (0.100f * sampleRate)).let { 10.0f.pow(it) } // 100 ms release

        val outputFloats = FloatArray(frames * channelCount)

        for (f in 0 until frames) {
            if (abs(currentLinearGain - targetLinGain) > 1e-6f) {
                if (currentLinearGain < targetLinGain) {
                    currentLinearGain = min(targetLinGain, currentLinearGain + gainStepPerSample)
                } else {
                    currentLinearGain = max(targetLinGain, currentLinearGain + gainStepPerSample)
                }
            }

            val readBase = lookaheadPos * channelCount
            val writeBase = f * channelCount

            var framePeak = 0.0f
            for (ch in 0 until channelCount) {
                val inSample = inputFloats[writeBase + ch] * currentLinearGain
                val absIn = abs(inSample)
                if (absIn > framePeak) framePeak = absIn

                val outSample = if (lookaheadFilled) lookaheadBuffer[readBase + ch] else 0.0f
                lookaheadBuffer[readBase + ch] = inSample
                outputFloats[writeBase + ch] = outSample
            }

            // O(1) running max update
            if (framePeak > currentBlockMax) currentBlockMax = framePeak
            blockSubPos++
            if (blockSubPos >= blockSize) {
                blockSubPos = 0
                blockMax[blockIdx] = currentBlockMax
                currentBlockMax = 0f
                blockIdx = (blockIdx + 1) % 4
                overallLookaheadMax = maxOf(blockMax[0], blockMax[1], blockMax[2], blockMax[3])
            }

            val peakCheck = max(overallLookaheadMax, framePeak)
            val requiredAtten = if (peakCheck > ceilingLinear) ceilingLinear / peakCheck else 1.0f
            if (requiredAtten < 0.999f) {
                if (limiterGainEnvelope > requiredAtten) {
                    limiterGainEnvelope = requiredAtten
                    limiterHitCount.incrementAndGet()
                }
            } else {
                limiterGainEnvelope = min(1.0f, limiterGainEnvelope + (1.0f - limiterGainEnvelope) * (1.0f - releaseCoeff))
            }

            for (ch in 0 until channelCount) {
                outputFloats[writeBase + ch] *= limiterGainEnvelope
            }

            lookaheadPos = (lookaheadPos + 1) % lookaheadFrames
            if (lookaheadPos == 0) lookaheadFilled = true
        }

        val outputBuffer = replaceOutputBuffer(remaining)
        inputBuffer.position(limit)
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            val shortBuf = outputBuffer.asShortBuffer()
            for (i in outputFloats.indices) {
                shortBuf.put((outputFloats[i].coerceIn(-1.0f, 1.0f) * 32767.0f).toInt().toShort())
            }
            outputBuffer.position(remaining)
        } else if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            outputBuffer.asFloatBuffer().put(outputFloats)
            outputBuffer.position(remaining)
        }
        outputBuffer.flip()
    }

    override fun onFlush() {
        super.onFlush()
        lookaheadBuffer.fill(0.0f)
        lookaheadPos = 0
        lookaheadFilled = false
        limiterGainEnvelope = 1.0f
        blockMax.fill(0f)
        currentBlockMax = 0f
        overallLookaheadMax = 0f
        blockSubPos = 0
        blockIdx = 0
    }

    override fun onReset() {
        super.onReset()
        if (currentItem.isNotBlank()) {
            logLimiterHitsAtEnd(currentItem)
            currentItem = ""
        }
        lookaheadBuffer = FloatArray(0)
        lookaheadPos = 0
        lookaheadFilled = false
        limiterGainEnvelope = 1.0f
        blockMax.fill(0f)
        currentBlockMax = 0f
        overallLookaheadMax = 0f
        blockSubPos = 0
        blockIdx = 0
    }

    companion object {
        fun dbToLinear(db: Float): Float {
            return 10.0f.pow(db / 20.0f)
        }
    }
}
