package com.librestatic.lightforge.feature.viewer.sphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SphereGyroTest {
    // Row-major device-to-world rotation matrices (world: x east, y north, z up).
    private val identity = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    @Test
    fun phoneLyingFlatLooksStraightDown() {
        // Identity: device -Z maps to world -Z, i.e. the back faces the floor.
        val look = SphereGyro.deviceLook(identity)!!
        assertEquals(-90f, look.pitchDegrees, 1e-3f)
    }

    @Test
    fun phoneUprightFacingNorthLooksAtTheHorizon() {
        // Phone upright: device y up(world z), device z toward the user; back faces north (world y).
        // device (x,y,z) -> world (x, -z, y): matrix rows are the world axes in device coordinates.
        val upright = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        val look = SphereGyro.deviceLook(upright)!!
        assertEquals(0f, look.azimuthDegrees, 1e-3f)
        assertEquals(0f, look.pitchDegrees, 1e-3f)
    }

    @Test
    fun turningRightIncreasesAzimuth() {
        // Rotate the upright phone 90 degrees clockwise seen from above: back now faces east.
        val east = floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f)
        val look = SphereGyro.deviceLook(east)!!
        assertEquals(90f, look.azimuthDegrees, 1e-3f)
        assertEquals(0f, look.pitchDegrees, 1e-3f)
    }

    @Test
    fun invalidMatricesAreIgnored() {
        assertNull(SphereGyro.deviceLook(FloatArray(4)))
        assertNull(SphereGyro.deviceLook(FloatArray(9) { Float.NaN }))
        assertNotNull(SphereGyro.deviceLook(identity))
    }

    @Test
    fun alignmentKeepsTheViewContinuousAndFollowsRelativeMotion() {
        val alignment = GyroAlignment()
        val view = SphereView(40f, 10f, 60f)
        alignment.align(view, DeviceLook(100f, -5f))
        // Same attitude: same view.
        val same = alignment.map(DeviceLook(100f, -5f), 60f, smoothing = 0f)
        assertEquals(40f, same.yawDegrees, 1e-3f)
        assertEquals(10f, same.pitchDegrees, 1e-3f)
        // Turn the phone 30 degrees right and up 20: the view follows.
        val moved = alignment.map(DeviceLook(130f, 15f), 60f, smoothing = 0f)
        assertEquals(70f, moved.yawDegrees, 1e-3f)
        assertEquals(30f, moved.pitchDegrees, 1e-3f)
    }

    @Test
    fun alignmentHandlesTheCompassSeam() {
        val alignment = GyroAlignment()
        alignment.align(SphereView(0f, 0f, 60f), DeviceLook(170f, 0f))
        val moved = alignment.map(DeviceLook(-170f, 0f), 60f, smoothing = 0f)
        assertEquals(20f, moved.yawDegrees, 1e-3f)
    }

    @Test
    fun nudgeShiftsThePairing() {
        val alignment = GyroAlignment()
        alignment.align(SphereView(0f, 0f, 60f), DeviceLook(0f, 0f))
        alignment.nudge(15f, -5f)
        val view = alignment.map(DeviceLook(0f, 0f), 60f, smoothing = 0f)
        assertEquals(15f, view.yawDegrees, 1e-3f)
        assertEquals(-5f, view.pitchDegrees, 1e-3f)
    }

    @Test
    fun smoothingLagsBehindTheSensor() {
        val alignment = GyroAlignment()
        alignment.align(SphereView(0f, 0f, 60f), DeviceLook(0f, 0f))
        val view = alignment.map(DeviceLook(10f, 0f), 60f, smoothing = 0.5f)
        assertEquals(5f, view.yawDegrees, 1e-3f)
    }
}
