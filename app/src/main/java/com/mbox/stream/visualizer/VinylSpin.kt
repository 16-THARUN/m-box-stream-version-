package com.mbox.stream.visualizer

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VinylSpin @Inject constructor() {

    companion object {
        const val SPEED_DEG_PER_SEC = 60f
        private const val EASE_DURATION_SEC = 0.600f
        private const val TAG = "MBoxVis"
    }

    var angle by mutableFloatStateOf(0f)
        private set

    var speedFactor by mutableFloatStateOf(0f)
        private set

    private var lastFrameNanos = 0L
    private var lastLogNanos = 0L
    private var accumulatedAngleInSec = 0f
    private var accumulatedTimeInSec = 0f

    fun update(isPlaying: Boolean, frameTimeNanos: Long, effectiveSpeed: Float = 1.0f) {
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameTimeNanos
            lastLogNanos = frameTimeNanos
            return
        }

        val dtSec = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
        lastFrameNanos = frameTimeNanos

        val dtClamped = dtSec.coerceIn(0f, 0.050f)

        if (isPlaying) {
            speedFactor = (speedFactor + dtClamped / EASE_DURATION_SEC).coerceAtMost(1f)
        } else {
            speedFactor = (speedFactor - dtClamped / EASE_DURATION_SEC).coerceAtLeast(0f)
        }

        val deltaAngle = SPEED_DEG_PER_SEC * speedFactor * dtClamped * effectiveSpeed
        angle = (angle + deltaAngle) % 360f

        accumulatedAngleInSec += deltaAngle
        accumulatedTimeInSec += dtSec

        if (frameTimeNanos - lastLogNanos >= 1_000_000_000L) {
            if (accumulatedTimeInSec > 0f && (isPlaying || speedFactor > 0f)) {
                val measuredDegPerSec = accumulatedAngleInSec / accumulatedTimeInSec
                Log.i(
                    TAG,
                    String.format(
                        java.util.Locale.US,
                        "MBoxVis spin deg/s=%.1f angle=%.1f factor=%.2f",
                        measuredDegPerSec,
                        angle,
                        speedFactor
                    )
                )
            }
            accumulatedAngleInSec = 0f
            accumulatedTimeInSec = 0f
            lastLogNanos = frameTimeNanos
        }
    }

    fun resetFrameClock() {
        lastFrameNanos = 0L
        lastLogNanos = 0L
        accumulatedAngleInSec = 0f
        accumulatedTimeInSec = 0f
    }
}
