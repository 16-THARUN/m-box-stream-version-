package com.mbox.stream.visualizer

import android.util.Log
import android.view.Choreographer
import com.mediaplayer.util.VisualizerManager
import com.mbox.stream.data.StreamSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Arrays
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

@Singleton
class AudioFeatureEngine @Inject constructor(
    private val visualizerManager: VisualizerManager,
    private val streamSettingsRepository: StreamSettingsRepository
) : Choreographer.FrameCallback {

    companion object {
        private const val TAG = "MBoxVis"
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val _featuresFlow = MutableStateFlow(AudioFeatures())
    val featuresFlow: StateFlow<AudioFeatures> = _featuresFlow.asStateFlow()

    @Volatile var isVisualizerActive = false
        private set

    var sensitivity = 1.0f

    // Internal state matching index.html
    private val edges = IntArray(257)
    private val rawTargetFft = FloatArray(256)
    private var sharedPeakFft = 0.08f
    private val targetFft = FloatArray(256)
    private val targetWave = FloatArray(1024)
    private val currentFft = FloatArray(256)
    private val currentWave = FloatArray(1024)

    private var curBass = 0f
    private var curMid = 0f
    private var curTreble = 0f
    private var curPulse = 0f
    private var curGlitch = 0f
    private var curBpm = 0

    private val bassHistory = FloatArray(43)
    private var historyCount = 0
    private var historyIdx = 0
    private var lastBeatTimeSec = 0.0
    private var beatCount = 0
    private val beatIntervals = ArrayList<Double>()

    private var updateCount = 0
    private var lastLogTimeMs = 0L
    private var lastCaptureTimeMs = 0L
    private var maxWaveSeenThisSec = 0f

    init {
        // Calculate 256 log-spaced bin edges between 30 Hz and 16 kHz
        val sampleRate = 48000f
        val hzPerBin = sampleRate / 2048f
        for (i in 0..256) {
            val freq = 30f * (16000f / 30f).pow(i / 256f)
            val bin = (freq / hzPerBin).roundToInt().coerceAtLeast(1)
            edges[i] = bin
        }
        for (i in 1..256) {
            if (edges[i] <= edges[i - 1]) {
                edges[i] = edges[i - 1] + 1
            }
        }

        // Primary source: collect 32 float FFT bands from VisualizerManager.fftFlow
        scope.launch {
            visualizerManager.fftFlow.collect { fft32 ->
                if (fft32.isNotEmpty()) {
                    lastCaptureTimeMs = System.currentTimeMillis()
                    val len = fft32.size
                    for (i in 0..255) {
                        val idx = (i * len / 256).coerceIn(0, len - 1)
                        val mag = fft32[idx]
                        val tilt = 1.0f + (i / 256.0f) * 0.6f
                        rawTargetFft[i] = (mag * sensitivity * tilt).coerceIn(0.0f, 2.0f)
                    }
                    updateCount++
                }
            }
        }

        // Secondary source: raw FFT if available
        scope.launch {
            visualizerManager.rawFftFlow.collect { rawFft ->
                if (rawFft.isNotEmpty()) {
                    lastCaptureTimeMs = System.currentTimeMillis()
                    processRawFft(rawFft)
                    updateCount++
                }
            }
        }

        // Waveform source
        scope.launch {
            visualizerManager.rawWaveFlow.collect { rawWave ->
                if (rawWave.isNotEmpty()) {
                    processRawWave(rawWave)
                }
            }
        }

        // Keep sensitivity synced
        scope.launch {
            streamSettingsRepository.visualizerSensitivity.collect { sens ->
                sensitivity = sens
            }
        }
    }

    fun startEngine() {
        if (!isVisualizerActive) {
            isVisualizerActive = true
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun stopEngine() {
        isVisualizerActive = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!isVisualizerActive) return

        val nowMs = System.currentTimeMillis()
        val isTimedOut = (nowMs - lastCaptureTimeMs > 300L)

        if (isTimedOut) {
            // No capture for 300 ms (or paused): clear rawTargetFft and decay state to 0
            Arrays.fill(rawTargetFft, 0f)
            Arrays.fill(targetFft, 0f)
            Arrays.fill(targetWave, 0f)

            for (i in 0..255) {
                currentFft[i] *= 0.85f
                if (currentFft[i] < 0.001f) currentFft[i] = 0f
            }
            for (i in 0..1023) {
                currentWave[i] *= 0.85f
                if (abs(currentWave[i]) < 0.001f) currentWave[i] = 0f
            }

            curBass *= 0.85f
            if (curBass < 0.001f) curBass = 0f
            curMid *= 0.85f
            if (curMid < 0.001f) curMid = 0f
            curTreble *= 0.85f
            if (curTreble < 0.001f) curTreble = 0f
            curPulse = 0f
            curGlitch = 0f
            curBpm = 0
            sharedPeakFft = (sharedPeakFft * 0.9995f).coerceAtLeast(0.08f)
        } else {
            val nowSec = frameTimeNanos / 1_000_000_000.0

            // Auto-gain scaling with one shared peak
            val maxRaw = rawTargetFft.maxOrNull() ?: 0f
            if (maxRaw > 0.001f) {
                sharedPeakFft = maxOf(maxRaw, sharedPeakFft * 0.9995f).coerceAtLeast(0.08f)
                for (i in 0..255) {
                    val raw = rawTargetFft[i]
                    targetFft[i] = (raw / (sharedPeakFft * 1.15f)).coerceIn(0f, 1f)
                }
            } else {
                sharedPeakFft = (sharedPeakFft * 0.9995f).coerceAtLeast(0.08f)
                for (i in 0..255) {
                    targetFft[i] = 0f
                }
            }

            // Smooth FFT towards target
            for (i in 0..255) {
                val target = targetFft[i]
                val cur = currentFft[i]
                currentFft[i] = if (target > cur) cur + (target - cur) * 0.4f else cur + (target - cur) * 0.15f
            }

            // Frequency analysis
            val rawBass = (rangeAvg(20f, 150f) * sensitivity).coerceIn(0f, 1f)
            val rawMid = (rangeAvg(150f, 2000f) * sensitivity * 1.1f).coerceIn(0f, 1f)
            val rawTreble = (rangeAvg(2000f, 16000f) * sensitivity * 1.2f).coerceIn(0f, 1f)

            fun sm(cur: Float, v: Float): Float {
                return if (v > cur) cur + (v - cur) * 0.5f else cur + (v - cur) * 0.12f
            }

            curBass = sm(curBass, rawBass)
            curMid = sm(curMid, rawMid)
            curTreble = sm(curTreble, rawTreble)

            // Beat detection
            bassHistory[historyIdx] = curBass
            historyIdx = (historyIdx + 1) % 43
            if (historyCount < 43) historyCount++

            var sumBass = 0f
            for (k in 0 until historyCount) sumBass += bassHistory[k]
            val meanBass = if (historyCount > 0) sumBass / historyCount else 0f

            var isBeat = false
            if (curBass > meanBass * 1.22f + 0.03f && curBass > 0.18f && (nowSec - lastBeatTimeSec > 0.26)) {
                isBeat = true
                beatCount++
                if (lastBeatTimeSec > 0) {
                    val interval = nowSec - lastBeatTimeSec
                    if (interval < 1.5) {
                        beatIntervals.add(interval)
                        if (beatIntervals.size > 12) beatIntervals.removeAt(0)
                        if (beatCount >= 4 && beatIntervals.size >= 3) {
                            val sorted = beatIntervals.sorted()
                            val median = sorted[sorted.size / 2]
                            curBpm = (60.0 / median).roundToInt().coerceIn(60, 200)
                        }
                    }
                }
                lastBeatTimeSec = nowSec
                curPulse = 1.0f
            }

            curPulse *= 0.9f
            val level = (curBass + curMid + curTreble) / 3f
            if (level > 0.55f && isBeat) {
                curGlitch = 1.0f
            }
            curGlitch *= 0.9f
        }

        val level = (curBass + curMid + curTreble) / 3f

        _featuresFlow.value = AudioFeatures(
            fft = currentFft.copyOf(),
            wave = currentWave.copyOf(),
            bass = curBass,
            mid = curMid,
            treble = curTreble,
            level = level,
            beat = (curPulse > 0.8f),
            pulse = curPulse,
            glitch = curGlitch,
            bpm = curBpm
        )

        // Log once per second
        if (nowMs - lastLogTimeMs >= 1000L) {
            var fftMax = 0f
            for (v in currentFft) if (v > fftMax) fftMax = v
            val waveMaxLogged = if (isTimedOut) 0f else maxWaveSeenThisSec

            Log.i(
                TAG,
                "features updates=$updateCount bass=${String.format(java.util.Locale.US, "%.2f", curBass)} mid=${String.format(java.util.Locale.US, "%.2f", curMid)} treble=${String.format(java.util.Locale.US, "%.2f", curTreble)} fftMax=${String.format(java.util.Locale.US, "%.2f", fftMax)} waveMax=${String.format(java.util.Locale.US, "%.2f", waveMaxLogged)} bpm=$curBpm"
            )
            updateCount = 0
            maxWaveSeenThisSec = 0f
            lastLogTimeMs = nowMs
        }

        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun processRawFft(fft: ByteArray) {
        val n = fft.size
        for (i in 0..255) {
            val startBin = edges[i]
            val endBin = edges[i + 1]
            var sumMag = 0f
            var count = 0

            for (k in startBin until endBin) {
                if (k * 2 + 1 < n) {
                    val real = fft[k * 2].toFloat()
                    val imag = fft[k * 2 + 1].toFloat()
                    val mag = (kotlin.math.hypot(real, imag) / 128f).coerceIn(0f, 1f)
                    sumMag += mag
                    count++
                }
            }

            val avg = if (count > 0) sumMag / count else 0f
            val tilt = 1.0f + (i / 256.0f) * 0.6f
            rawTargetFft[i] = (avg * sensitivity * tilt).coerceIn(0.0f, 2.0f)
        }
    }

    private fun processRawWave(wave: ByteArray) {
        val len = wave.size
        if (len > 0) {
            lastCaptureTimeMs = System.currentTimeMillis()
            var localMax = 0f
            for (i in 0..1023) {
                val srcIdx = (i * len / 1024).coerceIn(0, len - 1)
                val sample = ((wave[srcIdx].toInt() and 0xFF) - 128) / 128.0f
                targetWave[i] = sample
                val a = abs(sample)
                if (a > localMax) localMax = a
            }
            // Direct copy on new capture (no per-sample frame averaging)
            System.arraycopy(targetWave, 0, currentWave, 0, 1024)
            if (localMax > maxWaveSeenThisSec) {
                maxWaveSeenThisSec = localMax
            }
        }
    }

    private fun rangeAvg(loHz: Float, hiHz: Float): Float {
        val sampleRate = 48000f
        val hzPerBin = sampleRate / 2048f
        val startBin = (loHz / hzPerBin).roundToInt().coerceIn(1, 1023)
        val endBin = (hiHz / hzPerBin).roundToInt().coerceIn(1, 1023)

        var sum = 0f
        var count = 0
        for (k in startBin..endBin) {
            val idx = (k * 256 / 1024).coerceIn(0, 255)
            sum += targetFft[idx]
            count++
        }
        return if (count > 0) sum / count else 0f
    }
}
