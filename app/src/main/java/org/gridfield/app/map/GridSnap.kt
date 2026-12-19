package org.gridfield.app.map

import mil.nga.mgrs.MGRS
import mil.nga.mgrs.utm.UTM
import org.gridfield.app.data.Coordinate

/** Rounds a location to the nearest corner of the MGRS grid at a given spacing. */
internal object GridSnap {
    fun snap(point: Coordinate, meters: Int): Coordinate {
        if (meters <= 0 || point.lat !in -80.0..84.0) return point
        // Going through MGRS keeps the UTM zone the same one the grid overlay
        // and the coordinate readout use, including the Norway exceptions.
        val utm = MGRS.from(point.lon, point.lat).toUTM()
        val easting = Math.rint(utm.easting / meters) * meters
        val northing = Math.rint(utm.northing / meters) * meters
        val snapped = UTM.point(utm.zone, utm.hemisphere, easting, northing)
        if (snapped.latitude !in -90.0..90.0 || snapped.longitude !in -180.0..180.0) return point
        return Coordinate(snapped.latitude, snapped.longitude)
    }
}
