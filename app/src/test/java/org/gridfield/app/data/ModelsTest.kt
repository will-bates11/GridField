package org.gridfield.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ModelsTest {
    @Test
    fun coordinateRejectsValuesOutsideTheGlobe() {
        Coordinate(90.0, 180.0)
        Coordinate(-90.0, -180.0)
        assertThrows(IllegalArgumentException::class.java) { Coordinate(90.01, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Coordinate(0.0, -180.01) }
        assertThrows(IllegalArgumentException::class.java) { Coordinate(Double.NaN, 0.0) }
    }

    @Test
    fun areaRejectsInvertedOrOutOfRangeBounds() {
        assertThrows(IllegalArgumentException::class.java) { Area(10.0, 0.0, 5.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Area(0.0, 5.0, 1.0, 4.0) }
        assertThrows(IllegalArgumentException::class.java) { Area(-181.0, 0.0, 1.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Area(0.0, 0.0, 1.0, 91.0) }
    }

    @Test
    fun intersectionReturnsTheSharedRectangle() {
        val a = Area(0.0, 0.0, 10.0, 10.0)
        assertEquals(Area(5.0, 2.0, 10.0, 8.0), a.intersection(Area(5.0, 2.0, 20.0, 8.0)))
    }

    @Test
    fun intersectionIsNullForDisjointOrTouchingAreas() {
        val a = Area(0.0, 0.0, 10.0, 10.0)
        assertNull(a.intersection(Area(11.0, 0.0, 12.0, 10.0)))
        assertNull(a.intersection(Area(10.0, 0.0, 12.0, 10.0)))
    }

    @Test
    fun containsRequiresTheWholeArea() {
        val outer = Area(0.0, 0.0, 10.0, 10.0)
        assertTrue(outer.contains(Area(1.0, 1.0, 9.0, 9.0)))
        assertTrue(outer.contains(outer))
        assertFalse(outer.contains(Area(1.0, 1.0, 10.5, 9.0)))
    }

    @Test
    fun snappedExpandsOutwardToTheStep() {
        val view = Area(1.0005, 2.0005, 1.001, 2.001)
        val snapped = view.snapped(0.003)
        assertTrue(snapped.contains(view))
        assertTrue(snapped.east - snapped.west <= 0.003 + 1e-9)
        assertTrue(snapped.north - snapped.south <= 0.003 + 1e-9)
    }

    @Test
    fun snappedStaysInsideTheGlobe() {
        val world = Area(-180.0, -90.0, 180.0, 90.0)
        assertEquals(world, world.snapped(0.007))
    }

    @Test
    fun readBoundedReturnsContentUpToTheLimit() {
        val bytes = ByteArray(20_000) { (it % 251).toByte() }
        assertTrue(bytes.contentEquals(ByteArrayInputStream(bytes).readBounded(bytes.size)))
        assertEquals(0, ByteArrayInputStream(ByteArray(0)).readBounded(0).size)
    }

    @Test
    fun readBoundedRejectsContentOverTheLimit() {
        val bytes = ByteArray(20_000)
        assertThrows(IllegalArgumentException::class.java) {
            ByteArrayInputStream(bytes).readBounded(bytes.size - 1)
        }
    }
}
