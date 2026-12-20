package org.gridfield.app.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TileGapsTest {
    @Test
    fun aMissingTileCoversItselfAndItsDescendants() {
        val gaps = TileGaps()
        gaps.mark(20, 167_800, 405_300)

        assertTrue(gaps.covers(20, 167_800, 405_300))
        assertTrue(gaps.covers(21, 335_601, 810_600))
        assertTrue(gaps.covers(22, 671_203, 1_621_203))
    }

    @Test
    fun neighboursAndAncestorsAreNotCovered() {
        val gaps = TileGaps()
        gaps.mark(20, 167_800, 405_300)

        assertFalse(gaps.covers(20, 167_801, 405_300))
        assertFalse(gaps.covers(21, 335_602, 810_600))
        assertFalse(gaps.covers(19, 83_900, 202_650))
    }

    @Test
    fun ancestorsBelowTheFloorAreIgnored() {
        val gaps = TileGaps()
        gaps.mark(19, 83_900, 202_650)

        assertTrue(gaps.covers(21, 335_600, 810_600))
        assertFalse(gaps.covers(21, 335_600, 810_600, floor = 20))
    }

    @Test
    fun theOldestEntriesAreDroppedAtCapacity() {
        val gaps = TileGaps(capacity = 2)
        gaps.mark(20, 1, 1)
        gaps.mark(20, 2, 2)
        gaps.mark(20, 3, 3)

        assertFalse(gaps.covers(20, 1, 1))
        assertTrue(gaps.covers(20, 2, 2))
        assertTrue(gaps.covers(20, 3, 3))
    }

    @Test
    fun tilesAtTheEdgeOfTheDeepestLevelKeepDistinctKeys() {
        val gaps = TileGaps()
        val last = (1 shl 22) - 1
        gaps.mark(22, last, 0)

        assertTrue(gaps.covers(22, last, 0))
        assertFalse(gaps.covers(22, 0, last))
        assertFalse(gaps.covers(22, last, last))
    }
}
