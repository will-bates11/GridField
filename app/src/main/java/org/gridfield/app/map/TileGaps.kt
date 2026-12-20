package org.gridfield.app.map

/**
 * Remembers tiles that a pyramid does not have. A tile that is missing has no
 * descendants either, so requests below a recorded gap can be refused without
 * asking the server again.
 */
internal class TileGaps(private val capacity: Int = 4096) {
    private val absent = object : LinkedHashMap<Long, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Boolean>) = size > capacity
    }

    @Synchronized
    fun mark(z: Int, x: Int, y: Int) {
        absent[key(z, x, y)] = true
    }

    /** True when the tile or one of its ancestors down to [floor] is recorded as missing. */
    @Synchronized
    fun covers(z: Int, x: Int, y: Int, floor: Int = 0): Boolean {
        for (level in z downTo floor.coerceAtLeast(0)) {
            val shift = z - level
            if (absent[key(level, x shr shift, y shr shift)] == true) return true
        }
        return false
    }

    private fun key(z: Int, x: Int, y: Int) = (z.toLong() shl 58) or (x.toLong() shl 29) or y.toLong()
}
