package org.gridfield.app.map

/**
 * Remembers where satellite imagery past the standard level exists and where it
 * does not, so both map views can skip requests that are known to fail.
 */
internal class DeepImagery(private val first: Int = BaseMap.STANDARD_IMAGERY_ZOOM + 1) {
    enum class Probe { FOUND, ABSENT, FAILED }

    private val gaps = TileGaps()
    private val found = TileGaps()
    private val locks = Array(16) { Any() }

    /** True when the tile or one of its deep ancestors is known to have no imagery. */
    fun missing(z: Int, x: Int, y: Int) = z >= first && gaps.covers(z, x, y, first)

    fun record(z: Int, x: Int, y: Int, present: Boolean) {
        if (z >= first) (if (present) found else gaps).mark(z, x, y)
    }

    /**
     * Settles the deep levels above the tile, shallowest first, because one missing
     * ancestor answers for every tile below it. Returns false when the tile is not
     * worth requesting: an ancestor is missing, or one could not be checked.
     */
    fun reachable(z: Int, x: Int, y: Int, probe: (z: Int, x: Int, y: Int) -> Probe): Boolean {
        if (missing(z, x, y)) return false
        for (level in first until z) {
            val shift = z - level
            val px = x shr shift
            val py = y shr shift
            if (found.covers(level, px, py, level)) continue
            val result = synchronized(locks[(px * 31 + py) and 15]) {
                when {
                    gaps.covers(level, px, py, first) -> Probe.ABSENT
                    found.covers(level, px, py, level) -> Probe.FOUND
                    else -> probe(level, px, py).also { if (it != Probe.FAILED) record(level, px, py, it == Probe.FOUND) }
                }
            }
            if (result != Probe.FOUND) return false
        }
        return true
    }

    companion object {
        /** Shared by the 2D and 3D views, which read the same imagery service. */
        val shared = DeepImagery()
    }
}
