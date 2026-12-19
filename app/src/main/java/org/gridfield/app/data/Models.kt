package org.gridfield.app.data

import org.json.JSONArray
import kotlin.math.ceil
import kotlin.math.floor

data class Coordinate(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
    }
}

data class Area(val west: Double, val south: Double, val east: Double, val north: Double) {
    init {
        require(west in -180.0..180.0 && east in west..180.0)
        require(south in -90.0..90.0 && north in south..90.0)
    }

    fun contains(other: Area) = west <= other.west && east >= other.east &&
        south <= other.south && north >= other.north

    fun intersection(other: Area): Area? {
        val w = maxOf(west, other.west)
        val s = maxOf(south, other.south)
        val e = minOf(east, other.east)
        val n = minOf(north, other.north)
        return if (w < e && s < n) Area(w, s, e, n) else null
    }

    fun snapped(step: Double) = Area(
        (floor(west / step) * step).coerceAtLeast(-180.0),
        (floor(south / step) * step).coerceAtLeast(-90.0),
        (ceil(east / step) * step).coerceAtMost(180.0),
        (ceil(north / step) * step).coerceAtMost(90.0)
    )

    fun arcEnvelope() = "$west,$south,$east,$north"
    fun overpassBox() = "$south,$west,$north,$east"

    companion object {
        fun fromJson(a: JSONArray) = Area(a.getDouble(0), a.getDouble(1), a.getDouble(2), a.getDouble(3))
    }
}

enum class Layer { PARCEL, LANDMARK, ROAD, BUILDING, IMPORT }

sealed interface Shape {
    data class Pin(val point: Coordinate) : Shape
    data class Line(val points: List<Coordinate>) : Shape
    data class Polygon(val rings: List<List<Coordinate>>) : Shape
}

data class Feature(
    val id: String,
    val layer: Layer,
    val source: String,
    val title: String,
    val attributes: Map<String, String>,
    val shapes: List<Shape>
)

data class LayerResult(val features: List<Feature> = emptyList(), val notes: List<String> = emptyList())
data class ImportedLayer(val id: String, val name: String, val features: List<Feature>)
