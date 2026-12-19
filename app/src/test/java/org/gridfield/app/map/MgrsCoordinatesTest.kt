package org.gridfield.app.map

import org.gridfield.app.data.Coordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MgrsCoordinatesTest {
    private val eiffelTower = Coordinate(48.8584, 2.2945)

    @Test
    fun searchFindsTheDocumentedExample() {
        val found = MgrsCoordinates.search("31U DQ 48251 11932")
        assertEquals("31U DQ 48251 11932", found.text)
        assertEquals(20.0, found.zoom, 0.0)
        assertEquals(eiffelTower.lat, found.point.lat, 0.001)
        assertEquals(eiffelTower.lon, found.point.lon, 0.001)
    }

    @Test
    fun searchIgnoresSpacingAndCase() {
        val compact = MgrsCoordinates.search("31udq4825111932")
        val spaced = MgrsCoordinates.search("  31u dq 48251   11932 ")
        assertEquals("31U DQ 48251 11932", compact.text)
        assertEquals(compact, spaced)
    }

    @Test
    fun searchZoomFollowsReferencePrecision() {
        val zooms = listOf("31U", "31U DQ", "31U DQ 4 1", "31U DQ 48 11", "31U DQ 482 119",
            "31U DQ 4825 1193", "31U DQ 48251 11932").map { MgrsCoordinates.search(it).zoom }
        assertEquals(listOf(7.0, 10.0, 13.0, 15.0, 17.0, 19.0, 20.0), zooms)
    }

    @Test
    fun searchResultEncodesBackToTheSameCell() {
        for (reference in listOf("31U DQ 48 11", "19T CG 3070 9073", "18S UJ 23480 06470", "56H LH 34 51")) {
            val found = MgrsCoordinates.search(reference)
            val digits = reference.count(Char::isDigit) - reference.takeWhile(Char::isDigit).length
            assertEquals(reference, found.text)
            assertEquals(reference, MgrsCoordinates.at(found.point, digits))
        }
    }

    @Test
    fun squareSearchStaysInsideTheNamedSquare() {
        val found = MgrsCoordinates.search("31U DQ")
        assertEquals("31U DQ", found.text)
        assertTrue(MgrsCoordinates.at(found.point, 4)!!.startsWith("31U DQ "))
    }

    @Test
    fun zoneSearchCentersOnTheGridZone() {
        val found = MgrsCoordinates.search("31u")
        assertEquals("31U", found.text)
        assertTrue(found.point.lon in 0.0..6.0)
        assertTrue(found.point.lat in 48.0..56.0)
    }

    @Test
    fun searchRejectsInvalidReferences() {
        for (text in listOf("", "   ", "hello", "99Z AA 1 1", "31U DQ 482 11", "31I DQ 48 11", "48.85, 2.29")) {
            assertThrows(text, IllegalArgumentException::class.java) { MgrsCoordinates.search(text) }
        }
    }

    @Test
    fun formatsTheRequestedNumberOfDigits() {
        val full = MgrsCoordinates.at(MgrsCoordinates.search("31U DQ 48251 11932").point, 10)
        assertEquals("31U DQ 48251 11932", full)
        val point = MgrsCoordinates.search("31U DQ 48251 11932").point
        assertEquals("31U DQ 4825 1193", MgrsCoordinates.at(point, 8))
        assertEquals("31U DQ 482 119", MgrsCoordinates.at(point, 6))
        assertEquals("31U DQ 48 11", MgrsCoordinates.at(point, 4))
    }

    @Test
    fun coordinatesOutsideUtmCoverageHaveNoReference() {
        assertNull(MgrsCoordinates.at(Coordinate(84.5, 10.0), 8))
        assertNull(MgrsCoordinates.at(Coordinate(-80.5, 10.0), 8))
        assertTrue(MgrsCoordinates.at(Coordinate(83.9, 10.0), 8) != null)
    }

    @Test
    fun gridSpacingLabelFollowsTheZoomBands() {
        val labels = listOf(2.0, 4.9, 5.0, 8.9, 9.0, 12.0, 14.9, 15.0, 18.0, 20.9, 21.0, 22.0).map(::gridSpacing)
        assertEquals(listOf("Grid zones", "Grid zones", "100 km grid", "100 km grid", "10 km grid", "1 km grid",
            "1 km grid", "100 m grid", "10 m grid", "10 m grid", "1 m grid", "1 m grid"), labels)
    }
}
