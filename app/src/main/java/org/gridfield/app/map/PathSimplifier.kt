package org.gridfield.app.map

import kotlin.math.hypot

/** Thins a freehand stroke while keeping its shape (Ramer, Douglas, and Peucker). */
internal object PathSimplifier {
    /** Returns the indices of the points to keep. [tolerance] is in the same units as the points. */
    fun keep(points: List<Pair<Float, Float>>, tolerance: Float): List<Int> {
        if (points.size <= 2) return points.indices.toList()
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.lastIndex] = true
        val pending = ArrayDeque<Pair<Int, Int>>()
        pending.add(0 to points.lastIndex)
        while (pending.isNotEmpty()) {
            val (start, end) = pending.removeLast()
            var worst = -1
            var distance = tolerance
            for (i in start + 1 until end) {
                val d = distance(points[i], points[start], points[end])
                if (d > distance) {
                    distance = d
                    worst = i
                }
            }
            if (worst >= 0) {
                keep[worst] = true
                pending.add(start to worst)
                pending.add(worst to end)
            }
        }
        return points.indices.filter { keep[it] }
    }

    /** Distance from [p] to the segment from [a] to [b]. */
    fun distance(p: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>): Float {
        val dx = b.first - a.first
        val dy = b.second - a.second
        val length = dx * dx + dy * dy
        if (length == 0f) return hypot(p.first - a.first, p.second - a.second)
        val t = (((p.first - a.first) * dx + (p.second - a.second) * dy) / length).coerceIn(0f, 1f)
        return hypot(p.first - (a.first + t * dx), p.second - (a.second + t * dy))
    }
}
