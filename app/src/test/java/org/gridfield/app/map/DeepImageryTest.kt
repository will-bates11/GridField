package org.gridfield.app.map

import org.gridfield.app.map.DeepImagery.Probe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepImageryTest {
    private val imagery = DeepImagery(first = 20)
    private val probed = mutableListOf<Int>()

    private fun probe(answers: Map<Int, Probe>) = { z: Int, _: Int, _: Int ->
        probed += z
        answers.getValue(z)
    }

    @Test
    fun aMissingAncestorSettlesEveryTileBelowIt() {
        assertFalse(imagery.reachable(22, 400, 800, probe(mapOf(20 to Probe.ABSENT))))
        // A different level 22 tile under the same level 20 tile needs no request at all.
        assertFalse(imagery.reachable(22, 403, 803, probe(emptyMap())))
        assertTrue(imagery.missing(21, 201, 401))
        assertEquals(listOf(20), probed)
    }

    @Test
    fun foundAncestorsAreCheckedOnlyOnce() {
        val answers = mapOf(20 to Probe.FOUND, 21 to Probe.FOUND)
        assertTrue(imagery.reachable(22, 400, 800, probe(answers)))
        assertTrue(imagery.reachable(22, 401, 801, probe(answers)))
        assertEquals(listOf(20, 21), probed)
    }

    @Test
    fun theFirstDeepLevelNeedsNoAncestorCheck() {
        assertTrue(imagery.reachable(20, 100, 200, probe(emptyMap())))
        assertTrue(probed.isEmpty())
    }

    @Test
    fun aFailedCheckIsNotRemembered() {
        assertFalse(imagery.reachable(21, 200, 400, probe(mapOf(20 to Probe.FAILED))))
        assertFalse(imagery.missing(21, 200, 400))
        assertTrue(imagery.reachable(21, 200, 400, probe(mapOf(20 to Probe.FOUND))))
        assertEquals(listOf(20, 20), probed)
    }

    @Test
    fun recordedResultsForTheTileItselfAreKept() {
        imagery.record(21, 200, 400, false)
        assertFalse(imagery.reachable(22, 400, 800, probe(mapOf(20 to Probe.FOUND))))
        assertFalse(imagery.missing(21, 201, 400))
        // Levels the service always has are never recorded as gaps.
        imagery.record(19, 50, 100, false)
        assertFalse(imagery.missing(19, 50, 100))
    }
}
