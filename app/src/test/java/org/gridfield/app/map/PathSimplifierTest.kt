package org.gridfield.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PathSimplifierTest {
    @Test
    fun straightRunsCollapseToTheirEnds() {
        val points = (0..50).map { it.toFloat() to it * 0.01f }
        assertEquals(listOf(0, 50), PathSimplifier.keep(points, 2f))
    }

    @Test
    fun cornersAreKept() {
        val points = (0..10).map { it * 10f to 0f } + (1..10).map { 100f to it * 10f }
        assertEquals(listOf(0, 10, 20), PathSimplifier.keep(points, 2f))
    }

    @Test
    fun shortInputsAreReturnedWhole() {
        assertEquals(emptyList<Int>(), PathSimplifier.keep(emptyList(), 2f))
        assertEquals(listOf(0, 1), PathSimplifier.keep(listOf(0f to 0f, 5f to 5f), 2f))
    }

    @Test
    fun aWavyStrokeKeepsItsShapeWithFewerPoints() {
        val points = (0..200).map { it.toFloat() to (kotlin.math.sin(it / 15.0) * 40).toFloat() }
        val kept = PathSimplifier.keep(points, 2f)
        assertTrue(kept.size in 8..80)
        assertEquals(0, kept.first())
        assertEquals(200, kept.last())
    }

    @Test
    fun distanceIsMeasuredToTheSegmentNotTheInfiniteLine() {
        assertEquals(5f, PathSimplifier.distance(5f to 5f, 0f to 0f, 10f to 0f), 0.001f)
        assertEquals(5f, PathSimplifier.distance(15f to 0f, 0f to 0f, 10f to 0f), 0.001f)
        assertEquals(5f, PathSimplifier.distance(3f to 4f, 0f to 0f, 0f to 0f), 0.001f)
    }
}
