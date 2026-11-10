package com.librestatic.lightforge.feature.viewer.sphere

import com.librestatic.lightforge.core.mediastore.SphereCoverage
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where a sphere viewer looks: [yawDegrees] is the longitude of the view centre (0 is the middle of the
 * full panorama, positive turns right), [pitchDegrees] its latitude (positive looks up) and [fovDegrees]
 * the vertical field of view.
 */
internal data class SphereView(
    val yawDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val fovDegrees: Float = SphereMath.DefaultFov,
)

/** The longitude / latitude span, in degrees, that the picture covers. A full sphere wraps around horizontally. */
internal data class SphereLimits(
    val lonMin: Float,
    val lonMax: Float,
    val latMin: Float,
    val latMax: Float,
) {
    val wraps: Boolean get() = lonMax - lonMin >= 360f - Epsilon
    val coversPoles: Boolean get() = latMax - latMin >= 180f - Epsilon
    val centerLon: Float get() = (lonMin + lonMax) / 2f
    val centerLat: Float get() = (latMin + latMax) / 2f

    companion object {
        private const val Epsilon = 0.01f

        /** Full-sphere longitude 0 is the horizontal centre of the image; latitude 90 is its top edge. */
        fun of(coverage: SphereCoverage) = SphereLimits(
            lonMin = -180f + coverage.left * 360f,
            lonMax = -180f + (coverage.left + coverage.width) * 360f,
            latMin = 90f - (coverage.top + coverage.height) * 180f,
            latMax = 90f - coverage.top * 180f,
        )
    }
}

/** Camera maths of the sphere viewer, kept free of Android so it can be unit tested. */
internal object SphereMath {
    const val MinFov = 25f
    const val MaxFov = 110f
    const val DefaultFov = 75f

    /** Pitch never reaches the poles, where yaw and roll degenerate. */
    const val MaxPitch = 89f

    fun clampFov(fov: Float): Float = fov.coerceIn(MinFov, MaxFov)

    /** Longitude in [-180, 180). */
    fun wrapDegrees(angle: Float): Float {
        val wrapped = ((angle + 180f) % 360f + 360f) % 360f - 180f
        return wrapped
    }

    /** The first view of a picture: its centre, at the default zoom. */
    fun initialView(limits: SphereLimits): SphereView = clamp(
        SphereView(
            yawDegrees = limits.centerLon,
            pitchDegrees = if (limits.coversPoles) 0f else limits.centerLat,
        ),
        limits,
        aspect = 1f,
    )

    /** Pinch: a [scaleFactor] above 1 zooms in (narrower field of view). */
    fun zoom(view: SphereView, scaleFactor: Float, limits: SphereLimits, aspect: Float): SphereView {
        if (scaleFactor <= 0f || !scaleFactor.isFinite()) return view
        return clamp(view.copy(fovDegrees = clampFov(view.fovDegrees / scaleFactor)), limits, aspect)
    }

    /**
     * Drag of [dxPx] / [dyPx] over a view [heightPx] tall. The picture follows the finger, so dragging right
     * looks left and dragging down looks up; the angle per pixel is that of the vertical field of view.
     */
    fun drag(
        view: SphereView,
        dxPx: Float,
        dyPx: Float,
        heightPx: Float,
        limits: SphereLimits,
        aspect: Float,
    ): SphereView {
        if (heightPx <= 0f) return view
        val degreesPerPixel = view.fovDegrees / heightPx
        return clamp(
            view.copy(
                yawDegrees = view.yawDegrees - dxPx * degreesPerPixel,
                pitchDegrees = view.pitchDegrees + dyPx * degreesPerPixel,
            ),
            limits,
            aspect,
        )
    }

    /** Horizontal field of view for a vertical [fovDegrees] on a view of [aspect] (width / height). */
    fun horizontalFov(fovDegrees: Float, aspect: Float): Float {
        val half = tan(Math.toRadians(fovDegrees / 2.0)) * aspect
        return Math.toDegrees(2.0 * atan(half)).toFloat()
    }

    /**
     * Keeps [view] inside [limits]: a full sphere wraps in yaw and stops short of the poles; a partial
     * panorama never shows the empty area beyond its edges (or is centred when it is narrower than the view).
     */
    fun clamp(view: SphereView, limits: SphereLimits, aspect: Float): SphereView {
        val fov = clampFov(view.fovDegrees)
        val halfV = fov / 2f
        val halfH = horizontalFov(fov, aspect.coerceAtLeast(0.1f)) / 2f
        val yaw = if (limits.wraps) {
            wrapDegrees(view.yawDegrees)
        } else {
            clampAxis(view.yawDegrees, limits.lonMin + halfH, limits.lonMax - halfH, limits.centerLon)
        }
        val pitch = if (limits.coversPoles) {
            view.pitchDegrees.coerceIn(-MaxPitch, MaxPitch)
        } else {
            clampAxis(view.pitchDegrees, limits.latMin + halfV, limits.latMax - halfV, limits.centerLat)
        }
        return SphereView(yaw, pitch, fov)
    }

    private fun clampAxis(value: Float, min: Float, max: Float, center: Float): Float =
        if (min >= max) center else value.coerceIn(min, max)

    /** Unit vector the view centre looks at, in the world frame (x east, y up, z towards longitude 0). */
    fun lookVector(view: SphereView): FloatArray {
        val yaw = Math.toRadians(view.yawDegrees.toDouble())
        val pitch = Math.toRadians(view.pitchDegrees.toDouble())
        return floatArrayOf(
            (sin(yaw) * cos(pitch)).toFloat(),
            sin(pitch).toFloat(),
            (cos(yaw) * cos(pitch)).toFloat(),
        )
    }

    /** Longitude and latitude (degrees) a world direction points at; the inverse of [lookVector]. */
    fun lonLat(x: Float, y: Float, z: Float): Pair<Float, Float> {
        val lon = Math.toDegrees(kotlin.math.atan2(x.toDouble(), z.toDouble())).toFloat()
        val lat = Math.toDegrees(kotlin.math.asin(y.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        return lon to lat
    }

    /**
     * Texture coordinates (u, v in 0..1) of a longitude / latitude for a picture covering [coverage] of the
     * sphere, or null outside the covered area. This is what the fragment shader does per pixel.
     */
    fun textureCoordinate(lonDegrees: Float, latDegrees: Float, coverage: SphereCoverage): Pair<Float, Float>? {
        var uFull = lonDegrees / 360f + 0.5f
        val vFull = 0.5f - latDegrees / 180f
        // The panorama may start away from the seam: bring uFull to the representative nearest its coverage.
        while (uFull < coverage.left) uFull += 1f
        while (uFull >= coverage.left + 1f) uFull -= 1f
        val u = (uFull - coverage.left) / coverage.width
        val v = (vFull - coverage.top) / coverage.height
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null
        return u to v
    }
}
