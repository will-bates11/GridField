package org.gridfield.app.map

import mil.nga.grid.features.Point
import mil.nga.mgrs.MGRS
import mil.nga.mgrs.grid.GridType
import mil.nga.mgrs.gzd.GridZones
import mil.nga.mgrs.utm.UTM
import org.gridfield.app.data.Coordinate
import org.locationtech.jts.geom.Coordinate as Vertex
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.geom.GeometryFactory
import java.util.Locale

internal object MgrsCoordinates {
    data class Destination(val point: Coordinate, val zoom: Double, val text: String)

    fun at(point: Coordinate, digits: Int): String? {
        if (point.lat !in -80.0..84.0) return null
        return formatted(MGRS.from(point.lon, point.lat), GridType.withAccuracy(digits / 2))
    }

    fun search(raw: String): Destination {
        val text = asciiDigits(raw.filterNot(Char::isWhitespace).uppercase(Locale.ROOT))
        require(MGRS.isMGRS(text)) { "Enter an MGRS coordinate, such as 19T CG 3070 9073." }
        val groups = checkNotNull(referenceParts.matchEntire(text)).groupValues
        val zone = groups[1].toInt()
        val band = groups[2].single()
        val gridZone = requireNotNull(GridZones.getGridZone(zone, band))
        val type = MGRS.precision(text)
        val parsed = MGRS.parse(text)
        val mgrs = if (type == GridType.HUNDRED_KILOMETER) {
            // The NGA parser can adjust a square-only origin at the zone edge.
            // Restore the named square's actual UTM origin before clipping it.
            MGRS.create(zone, band, groups[3].single(), groups[4].single(), 0L, 0L)
        } else parsed
        val point = if (type == GridType.GZD) gridZone.bounds.centroid.toDegrees()
        else findCellPoint(mgrs, type)
        val zoom = when (type) {
            GridType.GZD -> 7.0
            GridType.HUNDRED_KILOMETER -> 10.0
            GridType.TEN_KILOMETER -> 13.0
            GridType.KILOMETER -> 15.0
            GridType.HUNDRED_METER -> 17.0
            GridType.TEN_METER -> 19.0
            GridType.METER -> 20.0
        }
        val display = if (type == GridType.GZD) "$zone$band" else formatted(mgrs, type)
        return Destination(Coordinate(point.latitude, point.longitude), zoom, display)
    }

    private fun findCellPoint(mgrs: MGRS, type: GridType): Point {
        val utm = mgrs.toUTM()
        val size = type.precision.toDouble()
        val expected = formatted(mgrs, type)
        fun at(e: Double, n: Double) =
            UTM.point(utm.zone, utm.hemisphere, utm.easting + e * size, utm.northing + n * size)
        fun matches(point: Point): Boolean = point.latitude in -80.0..84.0 &&
            point.longitude in -180.0..180.0 &&
            formatted(MGRS.from(point.longitude, point.latitude), type) == expected

        val middle = at(0.5, 0.5)
        if (matches(middle)) return middle

        // A square can extend beyond its grid zone, for example at Norway's
        // 31V/32V boundary. Use NGA's UTM cell and official zone bounds, clip
        // the cell footprint, then confirm that the destination encodes back.
        val box = mgrs.gridZone.bounds
        val bounds = Envelope(box.minLongitude, box.maxLongitude, box.minLatitude, box.maxLatitude)
        val steps = if (size >= 10_000) 16 else 1
        val boundary = buildList {
            for (i in 0 until steps) add(at(i.toDouble() / steps, 0.0))
            for (i in 0 until steps) add(at(1.0, i.toDouble() / steps))
            for (i in 0 until steps) add(at(1.0 - i.toDouble() / steps, 1.0))
            for (i in 0 until steps) add(at(0.0, 1.0 - i.toDouble() / steps))
            add(first())
        }
        val polygon = geometryFactory.createPolygon(boundary.map { Vertex(it.longitude, it.latitude) }.toTypedArray())
        val intersection = polygon.intersection(geometryFactory.toGeometry(bounds))
        val interior = intersection.interiorPoint.coordinate
        val candidates = sequence {
            if (interior != null) yield(Point.degrees(interior.x, interior.y))
            for (v in intersection.coordinates) yield(Point.degrees(v.x, v.y))
            // NGA rounds converted UTM positions. Sample just inside the legal
            // bounds as well as on them when a clipped cell is very narrow.
            val eps = 0.00000005
            for (candidate in boundary + middle) {
                yield(Point.degrees(
                    candidate.longitude.coerceIn(box.minLongitude + eps, box.maxLongitude - eps),
                    candidate.latitude.coerceIn(box.minLatitude + eps, box.maxLatitude - eps)
                ))
            }
            for (e in listOf(0.02, 0.5, 0.98)) for (n in listOf(0.02, 0.5, 0.98)) yield(at(e, n))
        }
        return candidates.firstOrNull(::matches)
            ?: throw IllegalArgumentException("The MGRS cell does not intersect its grid zone.")
    }

    private val geometryFactory = GeometryFactory()
    private val referenceParts = Regex("([0-9]{1,2})([A-Z])(?:([A-Z])([A-Z])([0-9]*))?")

    private fun formatted(value: MGRS, type: GridType): String = buildString {
        append(value.zone)
        append(value.band)
        if (type != GridType.GZD) {
            append(' ')
            append(value.columnRowId)
        }
        if (type.accuracy > 0) {
            val digits = asciiDigits(value.getEastingAndNorthing(type))
            append(' ')
            append(digits.take(type.accuracy))
            append(' ')
            append(digits.drop(type.accuracy))
        }
    }

    private fun asciiDigits(value: String) = value.map { ch ->
        ch.digitToIntOrNull()?.digitToChar() ?: ch
    }.joinToString("")
}
