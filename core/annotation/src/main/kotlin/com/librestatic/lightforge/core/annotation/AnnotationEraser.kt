package com.librestatic.lightforge.core.annotation

import kotlin.math.ceil
import kotlin.math.hypot

/**
 * Fills in points along each eraser segment. Touch samples can be far apart on a quick swipe, and the
 * eraser only tests points, so thin strokes between two samples would otherwise be missed.
 */
fun densifyEraserPath(points: List<AnnotationPoint>, maxStep: Float = 0.012f): List<AnnotationPoint> {
    if (points.size < 2) return points
    val result = ArrayList<AnnotationPoint>(points.size)
    result += points.first()
    for (index in 1 until points.size) {
        val from = points[index - 1]
        val to = points[index]
        val dx = to.x - from.x
        val dy = to.y - from.y
        val steps = ceil(hypot(dx, dy) / maxStep).toInt().coerceIn(1, 400)
        for (step in 1..steps) {
            val t = step / steps.toFloat()
            result += AnnotationPoint(from.x + dx * t, from.y + dy * t)
        }
    }
    return result
}
