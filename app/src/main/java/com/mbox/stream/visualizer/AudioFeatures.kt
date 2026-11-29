package com.mbox.stream.visualizer

data class AudioFeatures(
    val fft: FloatArray = FloatArray(256),
    val wave: FloatArray = FloatArray(1024),
    val bass: Float = 0f,
    val mid: Float = 0f,
    val treble: Float = 0f,
    val level: Float = 0f,
    val beat: Boolean = false,
    val pulse: Float = 0f,
    val glitch: Float = 0f,
    val bpm: Int = 120
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioFeatures) return false
        return fft.contentEquals(other.fft) &&
                wave.contentEquals(other.wave) &&
                bass == other.bass &&
                mid == other.mid &&
                treble == other.treble &&
                level == other.level &&
                beat == other.beat &&
                pulse == other.pulse &&
                glitch == other.glitch &&
                bpm == other.bpm
    }

    override fun hashCode(): Int {
        var result = fft.contentHashCode()
        result = 31 * result + wave.contentHashCode()
        result = 31 * result + bass.hashCode()
        result = 31 * result + mid.hashCode()
        result = 31 * result + treble.hashCode()
        result = 31 * result + level.hashCode()
        result = 31 * result + beat.hashCode()
        result = 31 * result + pulse.hashCode()
        result = 31 * result + glitch.hashCode()
        result = 31 * result + bpm
        return result
    }
}
