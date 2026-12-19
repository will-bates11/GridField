package org.gridfield.app.map

import org.gridfield.app.data.Coordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

class GridSnapTest {
    private fun meters(a: Coordinate, b: Coordinate): Double {
        val north = (a.lat - b.lat) * 111_320.0
        val east = (a.lon - b.lon) * 111_320.0 * cos(Math.toRadians(a.lat))
        return kotlin.math.hypot(north, east)
    }

    @Test
    fun snappedPointsSitOnGridCorners() {
        val point = Coordinate(38.889484, -77.035278)
        val hundred = GridSnap.snap(point, 100)
        val ten = GridSnap.snap(point, 10)
        // A 10 digit reference ends in the easting and northing to the meter.
        val coarse = MgrsCoordinates.at(hundred, 10)!!.replace(" ", "")
        assertTrue(coarse, coarse.substring(coarse.length - 10, coarse.length - 5).endsWith("00"))
        assertTrue(coarse, coarse.endsWith("00"))
        val fine = MgrsCoordinates.at(ten, 10)!!.replace(" ", "")
        assertTrue(fine, fine.substring(fine.length - 10, fine.length - 5).endsWith("0"))
        assertTrue(fine, fine.endsWith("0"))
    }

    @Test
    fun snappingMovesAPointNoFurtherThanHalfADiagonal() {
        listOf(Coordinate(38.889484, -77.035278), Coordinate(-33.8568, 151.2153), Coordinate(60.39, 5.32),
            Coordinate(0.0003, 32.5811)).forEach { point ->
            assertTrue(meters(point, GridSnap.snap(point, 100)) <= 71.5)
            assertTrue(meters(point, GridSnap.snap(point, 10)) <= 7.5)
        }
    }

    @Test
    fun snappingIsStable() {
        val once = GridSnap.snap(Coordinate(48.8584, 2.2945), 100)
        val twice = GridSnap.snap(once, 100)
        assertTrue(abs(once.lat - twice.lat) < 1e-6 && abs(once.lon - twice.lon) < 1e-6)
    }

    @Test
    fun noSpacingAndPolarPointsAreLeftAlone() {
        val point = Coordinate(48.8584, 2.2945)
        assertEquals(point, GridSnap.snap(point, 0))
        val polar = Coordinate(88.0, 10.0)
        assertEquals(polar, GridSnap.snap(polar, 100))
    }
}
