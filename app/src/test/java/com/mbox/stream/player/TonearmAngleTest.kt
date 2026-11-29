package com.mbox.stream.player

import com.mbox.stream.ui.faceplate.components.tonearmAngle
import org.junit.Assert.assertEquals
import org.junit.Test

class TonearmAngleTest {

    @Test
    fun testTonearmAngle_Stopped() {
        assertEquals(0f, tonearmAngle(0f, false), 0.001f)
        assertEquals(0f, tonearmAngle(0.5f, false), 0.001f)
        assertEquals(0f, tonearmAngle(1.0f, false), 0.001f)
    }

    @Test
    fun testTonearmAngle_0Percent() {
        assertEquals(22f, tonearmAngle(0f, true), 0.001f)
    }

    @Test
    fun testTonearmAngle_50Percent() {
        assertEquals(30f, tonearmAngle(0.5f, true), 0.001f)
    }

    @Test
    fun testTonearmAngle_100Percent() {
        assertEquals(38f, tonearmAngle(1f, true), 0.001f)
    }
}
