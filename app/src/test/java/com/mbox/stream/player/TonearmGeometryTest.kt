package com.mbox.stream.player

import com.mbox.stream.ui.faceplate.components.REST_ANGLE
import com.mbox.stream.ui.faceplate.components.VINYL_RADIUS
import com.mbox.stream.ui.faceplate.components.stylusDistanceFromRecordCenter
import com.mbox.stream.ui.faceplate.components.tonearmAngle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TonearmGeometryTest {

    @Test
    fun testTonearmAngle_Start() {
        val angle = tonearmAngle(0f, true)
        val rFrac = stylusDistanceFromRecordCenter(angle) / VINYL_RADIUS
        assertEquals(0.78f, rFrac, 0.01f)
    }

    @Test
    fun testTonearmAngle_End() {
        val angle = tonearmAngle(1f, true)
        val rFrac = stylusDistanceFromRecordCenter(angle) / VINYL_RADIUS
        assertEquals(0.40f, rFrac, 0.01f)
    }

    @Test
    fun testTonearmAngle_Mid() {
        val angle = tonearmAngle(0.5f, true)
        val rFrac = stylusDistanceFromRecordCenter(angle) / VINYL_RADIUS
        assertEquals(0.59f, rFrac, 0.01f)
    }

    @Test
    fun testRestAngle_OffRecord() {
        val rFrac = stylusDistanceFromRecordCenter(REST_ANGLE) / VINYL_RADIUS
        assertTrue("Rest angle stylus radius fraction should be > 1.10, but was $rFrac", rFrac > 1.10f)
    }
}
