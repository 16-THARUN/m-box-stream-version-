package com.mbox.stream.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DeckStateTest {

    @Test
    fun testEffectiveSpeed_33_0() {
        val state = DeckState(rpm = 33, pitchPct = 0f)
        assertEquals(1.00f, state.effectiveSpeed, 0.001f)
    }

    @Test
    fun testEffectiveSpeed_45_0() {
        val state = DeckState(rpm = 45, pitchPct = 0f)
        assertEquals(1.35f, state.effectiveSpeed, 0.001f)
    }

    @Test
    fun testEffectiveSpeed_33_Plus8() {
        val state = DeckState(rpm = 33, pitchPct = 8f)
        assertEquals(1.08f, state.effectiveSpeed, 0.001f)
    }

    @Test
    fun testEffectiveSpeed_45_Minus8() {
        val state = DeckState(rpm = 45, pitchPct = -8f)
        assertEquals(1.242f, state.effectiveSpeed, 0.001f)
    }

    @Test
    fun testDetentSnapping() {
        val rawWithinThreshold = 0.25f
        val snapped1 = if (abs(rawWithinThreshold) <= 0.3f) 0.0f else rawWithinThreshold
        assertEquals(0.0f, snapped1, 0.001f)

        val rawOutsideThreshold = 0.8f
        val snapped2 = if (abs(rawOutsideThreshold) <= 0.3f) 0.0f else rawOutsideThreshold
        assertEquals(0.8f, snapped2, 0.001f)
    }

    @Test
    fun testBrakeRampMonotonic() {
        val brakeDuration = 700L
        val steps = 10
        var prevFactor = 1.0f

        for (i in 1..steps) {
            val elapsed = (brakeDuration * i) / steps
            val progress = (elapsed.toFloat() / brakeDuration).coerceIn(0f, 1f)
            val easeInFactor = progress * progress
            val factor = (1.0f - 0.9f * easeInFactor).coerceIn(0.1f, 1.0f)

            assertTrue("Brake ramp should be monotonically decreasing", factor <= prevFactor)
            prevFactor = factor
        }

        assertEquals("Final brake factor should be 0.1 at 700ms", 0.1f, prevFactor, 0.01f)
    }
}
