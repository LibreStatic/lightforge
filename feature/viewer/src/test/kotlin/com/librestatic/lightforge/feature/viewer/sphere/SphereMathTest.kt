package com.librestatic.lightforge.feature.viewer.sphere

import com.librestatic.lightforge.core.mediastore.SphereCoverage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SphereMathTest {
    private val full = SphereLimits.of(SphereCoverage.Full)

    @Test
    fun fovClampsToBounds() {
        assertEquals(SphereMath.MinFov, SphereMath.clampFov(1f), 0f)
        assertEquals(SphereMath.MaxFov, SphereMath.clampFov(500f), 0f)
        assertEquals(60f, SphereMath.clampFov(60f), 0f)
    }

    @Test
    fun pinchZoomsInAndOutWithinBounds() {
        val start = SphereView(fovDegrees = 75f)
        assertEquals(37.5f, SphereMath.zoom(start, 2f, full, 1f).fovDegrees, 1e-4f)
        assertEquals(SphereMath.MinFov, SphereMath.zoom(start, 100f, full, 1f).fovDegrees, 0f)
        assertEquals(SphereMath.MaxFov, SphereMath.zoom(start, 0.01f, full, 1f).fovDegrees, 0f)
        assertEquals(start, SphereMath.zoom(start, 0f, full, 1f))
        assertEquals(start, SphereMath.zoom(start, Float.NaN, full, 1f))
    }

    @Test
    fun dragFollowsTheFinger() {
        val start = SphereView(0f, 0f, 60f)
        // 60 degrees over 600 px: 0.1 degree per px.
        val dragged = SphereMath.drag(start, dxPx = 100f, dyPx = 50f, heightPx = 600f, limits = full, aspect = 1f)
        assertEquals(-10f, dragged.yawDegrees, 1e-4f)
        assertEquals(5f, dragged.pitchDegrees, 1e-4f)
    }

    @Test
    fun fullSphereWrapsYawAndStopsBeforeThePoles() {
        val wrapped = SphereMath.clamp(SphereView(190f, 0f, 60f), full, 1f)
        assertEquals(-170f, wrapped.yawDegrees, 1e-3f)
        val up = SphereMath.drag(SphereView(0f, 80f, 60f), 0f, 5000f, 600f, full, 1f)
        assertEquals(SphereMath.MaxPitch, up.pitchDegrees, 0f)
        val down = SphereMath.drag(SphereView(0f, -80f, 60f), 0f, -5000f, 600f, full, 1f)
        assertEquals(-SphereMath.MaxPitch, down.pitchDegrees, 0f)
    }

    @Test
    fun partialPanoramaNeverShowsBeyondItsEdges() {
        // Covers longitude -45..45 and latitude -10..10 (a 90 x 20 degree strip).
        val coverage = SphereCoverage(left = 0.375f, top = 0.4444444f, width = 0.25f, height = 0.1111111f)
        val limits = SphereLimits.of(coverage)
        assertEquals(-45f, limits.lonMin, 1e-3f)
        assertEquals(45f, limits.lonMax, 1e-3f)
        assertEquals(-10f, limits.latMin, 1e-2f)
        assertEquals(10f, limits.latMax, 1e-2f)
        // Narrow field of view: yaw may roam, but its edges stay inside the strip.
        val narrow = SphereMath.clamp(SphereView(80f, 0f, 30f), limits, 1f)
        val halfH = SphereMath.horizontalFov(30f, 1f) / 2f
        assertEquals(45f - halfH, narrow.yawDegrees, 1e-3f)
        // The strip is only 20 degrees tall: a 30 degree view is centred vertically.
        assertEquals(0f, narrow.pitchDegrees, 1e-2f)
    }

    @Test
    fun initialViewIsTheCentreOfTheCoverage() {
        assertEquals(SphereView(0f, 0f, SphereMath.DefaultFov), SphereMath.initialView(full))
        val limits = SphereLimits.of(SphereCoverage(0.5f, 0.25f, 0.5f, 0.5f))
        val view = SphereMath.initialView(limits)
        assertEquals(90f, view.yawDegrees, 1e-3f)
        assertEquals(0f, view.pitchDegrees, 1e-3f)
    }

    @Test
    fun lookVectorAndLonLatAreInverse() {
        val view = SphereView(35f, -20f, 60f)
        val v = SphereMath.lookVector(view)
        val (lon, lat) = SphereMath.lonLat(v[0], v[1], v[2])
        assertEquals(35f, lon, 1e-3f)
        assertEquals(-20f, lat, 1e-3f)
        val forward = SphereMath.lookVector(SphereView())
        assertEquals(1f, forward[2], 1e-6f)
    }

    @Test
    fun textureCoordinateOfFullAndPartialSpheres() {
        val centre = SphereMath.textureCoordinate(0f, 0f, SphereCoverage.Full)!!
        assertEquals(0.5f, centre.first, 1e-6f)
        assertEquals(0.5f, centre.second, 1e-6f)
        val topLeft = SphereMath.textureCoordinate(-180f, 90f, SphereCoverage.Full)!!
        assertEquals(0f, topLeft.first, 1e-6f)
        assertEquals(0f, topLeft.second, 1e-6f)
        val partial = SphereCoverage(left = 0.25f, top = 0.25f, width = 0.5f, height = 0.5f)
        assertNotNull(SphereMath.textureCoordinate(0f, 0f, partial))
        assertEquals(0.5f, SphereMath.textureCoordinate(0f, 0f, partial)!!.first, 1e-6f)
        assertNull(SphereMath.textureCoordinate(150f, 0f, partial))
        assertNull(SphereMath.textureCoordinate(0f, 80f, partial))
    }

    @Test
    fun horizontalFovGrowsWithAspect() {
        assertEquals(60f, SphereMath.horizontalFov(60f, 1f), 1e-3f)
        assertTrue(SphereMath.horizontalFov(60f, 2f) > 90f)
    }

    @Test
    fun wrapDegreesStaysInRange() {
        assertEquals(-170f, SphereMath.wrapDegrees(190f), 1e-4f)
        assertEquals(170f, SphereMath.wrapDegrees(-190f), 1e-4f)
        assertEquals(0f, SphereMath.wrapDegrees(720f), 1e-4f)
    }
}
