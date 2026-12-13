package com.mbox.stream.player

import com.mbox.stream.ui.faceplate.components.REST_ANGLE
import com.mbox.stream.ui.faceplate.components.VINYL_RADIUS
import com.mbox.stream.ui.faceplate.components.stylusDistanceFromRecordCenter
import com.mbox.stream.ui.faceplate.components.tonearmAngle
import org.junit.Assert.assertEquals
import org.junit.Test

class TonearmAngleTest {

    @Test
    fun testTonearmAngle_Stopped() {
        assertEquals(REST_ANGLE, tonearmAngle(0f, false), 0.001f)
    }

    @Test
    fun testTonearmAngle_Paused() {
        val angle05 = tonearmAngle(0.5f, false)
        val targetDist05 = 0.59f * VINYL_RADIUS
        val actualDist05 = stylusDistanceFromRecordCenter(angle05)
        assertEquals(targetDist05, actualDist05, targetDist05 * 0.05f)
    }

    @Test
    fun testTonearmAngle_Progress0() {
        val angle = tonearmAngle(0f, true)
        val targetDist = 0.78f * VINYL_RADIUS
        val actualDist = stylusDistanceFromRecordCenter(angle)
        assertEquals(targetDist, actualDist, targetDist * 0.05f)
    }

    @Test
    fun testTonearmAngle_Progress50() {
        val angle = tonearmAngle(0.5f, true)
        val targetDist = 0.59f * VINYL_RADIUS
        val actualDist = stylusDistanceFromRecordCenter(angle)
        assertEquals(targetDist, actualDist, targetDist * 0.05f)
    }

    @Test
    fun testTonearmAngle_Progress100() {
        val angle = tonearmAngle(1f, true)
        val targetDist = 0.40f * VINYL_RADIUS
        val actualDist = stylusDistanceFromRecordCenter(angle)
        assertEquals(targetDist, actualDist, targetDist * 0.05f)
    }
}
