package com.mbox.stream.player

import android.util.Log
import androidx.media3.session.MediaController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SleepTimerMode {
    object Off : SleepTimerMode
    data class Minutes(val totalMinutes: Int) : SleepTimerMode
    object EndOfSong : SleepTimerMode
}

data class SleepTimerState(
    val mode: SleepTimerMode = SleepTimerMode.Off,
    val remainingMs: Long = 0L,
    val isActive: Boolean = false
) {
    val displayLabel: String
        get() = when (mode) {
            is SleepTimerMode.Off -> "SLEEP"
            is SleepTimerMode.EndOfSong -> "SLEEP · END OF SONG"
            is SleepTimerMode.Minutes -> {
                val totalSeconds = (remainingMs / 1000L).coerceAtLeast(0L)
                val m = totalSeconds / 60
                val s = totalSeconds % 60
                String.format(java.util.Locale.US, "SLEEP %02d:%02d", m, s)
            }
        }
}

class SleepTimerManager(
    private val scope: CoroutineScope,
    private val getMediaController: () -> MediaController?
) {
    private val TAG = "MBoxSleep"

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private var timerJob: Job? = null

    fun setTimerMinutes(minutes: Int) {
        timerJob?.cancel()

        if (minutes <= 0) {
            cancel()
            return
        }

        val totalMs = minutes * 60 * 1000L
        _state.value = SleepTimerState(
            mode = SleepTimerMode.Minutes(minutes),
            remainingMs = totalMs,
            isActive = true
        )
        Log.i(TAG, "MBoxSleep: set ${minutes}m ($totalMs ms)")

        timerJob = scope.launch(Dispatchers.Main) {
            val startTime = System.currentTimeMillis()
            var remaining = totalMs

            while (remaining > 0 && isActive) {
                delay(500L)
                val elapsed = System.currentTimeMillis() - startTime
                remaining = (totalMs - elapsed).coerceAtLeast(0L)

                _state.value = _state.value.copy(remainingMs = remaining)

                // Last 10s: volume fade out
                if (remaining in 1L..10000L) {
                    val fadeFactor = (remaining / 10000.0f).coerceIn(0.0f, 1.0f)
                    try { getMediaController()?.volume = fadeFactor } catch (_: Throwable) {}
                }

                if (remaining <= 0L) {
                    Log.i(TAG, "MBoxSleep: fired (${minutes}m finished)")
                    try {
                        getMediaController()?.pause()
                        getMediaController()?.volume = 1.0f
                    } catch (_: Throwable) {}
                    _state.value = SleepTimerState()
                    break
                }
            }
        }
    }

    fun setEndOfSong() {
        timerJob?.cancel()
        resetVolume()
        _state.value = SleepTimerState(
            mode = SleepTimerMode.EndOfSong,
            remainingMs = 0L,
            isActive = true
        )
        Log.i(TAG, "MBoxSleep: set EndOfSong")
    }

    fun onTrackEnded() {
        if (_state.value.mode is SleepTimerMode.EndOfSong && _state.value.isActive) {
            Log.i(TAG, "MBoxSleep: fired (End of Song reached)")
            try {
                getMediaController()?.pause()
                resetVolume()
            } catch (_: Throwable) {}
            _state.value = SleepTimerState()
        }
    }

    fun cancel() {
        timerJob?.cancel()
        resetVolume()
        _state.value = SleepTimerState()
        Log.i(TAG, "MBoxSleep: cancelled")
    }

    private fun resetVolume() {
        try {
            getMediaController()?.volume = 1.0f
        } catch (_: Throwable) {}
    }
}
