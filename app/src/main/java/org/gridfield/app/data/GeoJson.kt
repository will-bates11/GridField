package org.gridfield.app.data

import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.objects(): Sequence<JSONObject> =
    (0 until length()).asSequence().mapNotNull(::optJSONObject)

internal fun JSONArray.arrays(): Sequence<JSONArray> =
    (0 until length()).asSequence().mapNotNull(::optJSONArray)

internal fun JSONObject.attributes(): Map<String, String> =
    keys().asSequence().filterNot(::isNull).associateWith { get(it).toString() }

internal object GeoJson {
    fun features(
        root: JSONObject,
        layer: Layer,
        source: String,
        fallbackName: String,
        properties: (JSONObject) -> Map<String, String> = { it.attributes() },
        parcelLabels: Boolean = false
    ): List<Feature> {
        val objects = when (root.optString("type")) {
            "FeatureCollection" -> root.getJSONArray("features").objects()
            "Feature" -> sequenceOf(root)
            else -> sequenceOf(JSONObject().put("geometry", root))
        }
        return objects.mapIndexedNotNull { index, obj ->
            val geom = obj.optJSONObject("geometry") ?: return@mapIndexedNotNull null
            val shapes = shapes(geom, 0)
            if (shapes.isEmpty()) return@mapIndexedNotNull null
            val values = properties(obj.optJSONObject("properties") ?: JSONObject())
            val title = if (parcelLabels) values["APN"]?.let { "Parcel $it" } else {
                values.entries.firstOrNull {
                    it.key.equals("name", true) || it.key.equals("title", true)
                }?.value
            }
            val id = obj.optString("id").ifBlank { index.toString() }
            Feature("$source/$id", layer, source, title ?: fallbackName, values, shapes)
        }.toList()
    }

    private fun shapes(geom: JSONObject, depth: Int): List<Shape> {
        require(depth <= 32) { "GeoJSON geometry collections are nested too deeply." }
        val coordinates = geom.optJSONArray("coordinates")
        return when (val type = geom.getString("type")) {
            "GeometryCollection" -> geom.getJSONArray("geometries").objects().flatMap {
                shapes(it, depth + 1)
            }.toList()
            "Point" -> listOf(Shape.Pin(point(requireNotNull(coordinates))))
            "MultiPoint" -> requireNotNull(coordinates).arrays().map { Shape.Pin(point(it)) }.toList()
            "LineString" -> listOfNotNull(line(requireNotNull(coordinates)))
            "MultiLineString" -> requireNotNull(coordinates).arrays().mapNotNull(::line).toList()
            "Polygon" -> listOfNotNull(polygon(requireNotNull(coordinates)))
            "MultiPolygon" -> requireNotNull(coordinates).arrays().mapNotNull(::polygon).toList()
            else -> throw IllegalArgumentException("Unsupported GeoJSON geometry: $type")
        }
    }

    private fun line(array: JSONArray): Shape.Line? =
        array.arrays().map(::point).toList().takeIf { it.size >= 2 }?.let(Shape::Line)

    private fun polygon(array: JSONArray): Shape.Polygon? {
        val exterior = array.optJSONArray(0)?.let(::ring) ?: return null
        val interiors = array.arrays().drop(1).mapNotNull(::ring).toList()
        return Shape.Polygon(listOf(exterior) + interiors)
    }

    private fun ring(array: JSONArray): List<Coordinate>? =
        array.arrays().map(::point).toList().let { points ->
            if (points.size > 1 && points.first() == points.last()) points.dropLast(1) else points
        }.takeIf { it.size >= 3 }

    private fun point(array: JSONArray) = Coordinate(array.getDouble(1), array.getDouble(0))
}
