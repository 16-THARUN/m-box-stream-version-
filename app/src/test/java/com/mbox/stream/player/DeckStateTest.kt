package com.mbox.stream.player

import org.junit.Assert.assertEquals
import org.junit.Test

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
}
