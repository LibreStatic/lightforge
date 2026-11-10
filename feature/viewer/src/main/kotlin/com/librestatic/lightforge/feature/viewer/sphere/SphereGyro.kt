package com.librestatic.lightforge.feature.viewer.sphere

import kotlin.math.asin
import kotlin.math.atan2

/** Where the back of the phone points: [azimuthDegrees] is the compass heading, [pitchDegrees] the elevation. */
internal data class DeviceLook(val azimuthDegrees: Float, val pitchDegrees: Float)

/**
 * Maps the phone's attitude to a sphere view so the phone acts as a window onto the picture. Pure maths:
 * the caller feeds the 3x3 row-major rotation matrix of `SensorManager.getRotationMatrixFromVector`
 * (device to world: x east, y north, z up).
 */
internal object SphereGyro {
    /** Direction of the device's -Z axis (out of the back, the way the camera looks) in the world frame. */
    fun deviceLook(rotationMatrix: FloatArray): DeviceLook? {
        if (rotationMatrix.size < 9) return null
        val east = -rotationMatrix[2]
        val north = -rotationMatrix[5]
        val up = -rotationMatrix[8]
        if (!east.isFinite() || !north.isFinite() || !up.isFinite()) return null
        val azimuth = Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat()
        val pitch = Math.toDegrees(asin(up.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        return DeviceLook(azimuth, pitch)
    }
}

/**
 * Keeps the view continuous when the motion control is switched on or the view is reset: the phone's
 * current attitude is paired with the view's current direction (an offset), and later sensor readings move
 * the view relative to that pairing. Dragging with a finger while motion control is on shifts the offset.
 */
internal class GyroAlignment {
    private var yawOffset = 0f
    private var pitchOffset = 0f
    private var smoothed: DeviceLook? = null

    /** Pairs the phone's [look] with the direction [view] currently shows. */
    fun align(view: SphereView, look: DeviceLook) {
        yawOffset = SphereMath.wrapDegrees(view.yawDegrees - look.azimuthDegrees)
        pitchOffset = view.pitchDegrees - look.pitchDegrees
        smoothed = look
    }

    /** A finger drag adds to the pairing so the next sensor reading keeps the dragged direction. */
    fun nudge(deltaYaw: Float, deltaPitch: Float) {
        yawOffset += deltaYaw
        pitchOffset += deltaPitch
    }

    /** The view for a new sensor [look], low-pass filtered by [smoothing] (0 = raw, closer to 1 = slower). */
    fun map(look: DeviceLook, fovDegrees: Float, smoothing: Float = DefaultSmoothing): SphereView {
        val previous = smoothed
        val filtered = if (previous == null) look else DeviceLook(
            azimuthDegrees = previous.azimuthDegrees +
                SphereMath.wrapDegrees(look.azimuthDegrees - previous.azimuthDegrees) * (1f - smoothing),
            pitchDegrees = previous.pitchDegrees + (look.pitchDegrees - previous.pitchDegrees) * (1f - smoothing),
        )
        smoothed = filtered
        return SphereView(
            yawDegrees = SphereMath.wrapDegrees(filtered.azimuthDegrees + yawOffset),
            pitchDegrees = filtered.pitchDegrees + pitchOffset,
            fovDegrees = fovDegrees,
        )
    }

    companion object {
        const val DefaultSmoothing = 0.6f
    }
}
