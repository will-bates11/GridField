package org.gridfield.app.map

import android.graphics.Path
import org.gridfield.app.data.OsmTile
import org.gridfield.app.data.OsmTileDecoder
import org.gridfield.app.proto.VectorTile
import org.locationtech.jts.geom.Envelope
import org.locationtech.jts.index.strtree.STRtree

internal const val STREET_DETAIL_ZOOM = 15.0
internal const val STREET_SOURCE_ZOOM = 14
internal const val STREET_EXTENT = 4096f

internal enum class StreetPaint {
    PARK, WATER, STREAM, BUILDING, TRACK, LOCAL, MAIN, HIGHWAY, RAIL
}

internal enum class StreetLabelType { MAIN, LOCAL, PLACE, ADDRESS }

internal class StreetPath(val style: StreetPaint, private val parts: List<FloatArray>, val closed: Boolean) {
    // Only shapes that reach the viewport need an Android graphics path.
    val path: Path by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            fillType = Path.FillType.EVEN_ODD
            for (points in parts) {
                moveTo(points[0], points[1])
                for (index in 2 until points.size step 2) lineTo(points[index], points[index + 1])
                if (closed) close()
            }
        }
    }
}
internal data class StreetLabel(val text: String, val style: StreetLabelType, val path: FloatArray)

internal class StreetScene private constructor(
    val tile: OsmTile,
    private val geometry: STRtree,
    private val names: STRtree
) {
    @Suppress("UNCHECKED_CAST")
    fun paths(bounds: Envelope): List<StreetPath> = geometry.query(bounds) as List<StreetPath>

    @Suppress("UNCHECKED_CAST")
    fun labels(bounds: Envelope): List<StreetLabel> = names.query(bounds) as List<StreetLabel>

    companion object {
        private val shapes = setOf("ocean", "water_polygons", "water_lines", "land", "sites",
            "buildings", "streets", "street_polygons", "pier_polygons")
        private val captions = setOf("street_labels", "streets_polygons_labels", "place_labels",
            "water_polygons_labels", "water_lines_labels", "addresses")
        private val green = setOf("park", "nature_reserve", "garden", "playground", "recreation_ground",
            "national_park", "village_green", "recreation", "golf_course", "forest", "wood", "grass",
            "meadow", "cemetery", "allotments", "pitch")
        private val trail = setOf("track", "footway", "path", "bridleway", "cycleway", "steps", "corridor")
        private val local = setOf("residential", "unclassified", "service", "living_street", "pedestrian", "road")
        private val main = setOf("primary", "secondary", "tertiary")
        private val highway = setOf("motorway", "trunk")

        fun decode(tile: OsmTile, bytes: ByteArray): StreetScene {
            val content = VectorTile.Tile.parseFrom(bytes)
            val geometry = STRtree()
            val names = STRtree()
            for (layer in content.layersList) {
                val name = layer.name
                if (layer.version != 2 || layer.extent !in 1..65536 || (name !in shapes && name !in captions)) continue
                val factor = STREET_EXTENT / layer.extent
                for (item in layer.featuresList) {
                    val attrs = if (name in setOf("ocean", "buildings", "pier_polygons", "water_polygons", "water_lines")) {
                        emptyMap()
                    } else OsmTileDecoder.properties(layer, item)
                    val style = if (name in shapes) style(name, attrs) else null
                    val text = if (name == "addresses") attrs["housenumber"] else
                        attrs["name"] ?: attrs["name_en"] ?: attrs["ref"]
                    if (style == null && (name !in captions || text.isNullOrBlank())) continue
                    val parsed = OsmTileDecoder.geometry(item, layer.extent) ?: continue
                    if (style != null) {
                        val polygons = item.type == VectorTile.Tile.GeomType.POLYGON
                        val parts = if (polygons) parsed.polygonRings() else parsed.paths.map(::listOf)
                        for (part in parts) {
                            val bounds = Envelope()
                            val points = part.filter { it.size >= 2 }.map { path ->
                                val coordinates = FloatArray(path.size * 2)
                                path.forEachIndexed { index, vertex ->
                                    val x = vertex.x * factor
                                    val y = vertex.y * factor
                                    bounds.expandToInclude(x.toDouble(), y.toDouble())
                                    coordinates[index * 2] = x
                                    coordinates[index * 2 + 1] = y
                                }
                                coordinates
                            }
                            if (!bounds.isNull) geometry.insert(bounds, StreetPath(style, points, polygons))
                        }
                    } else if (!text.isNullOrBlank()) {
                        val kind = attrs["kind"].orEmpty().removeSuffix("_link")
                        val label = when (name) {
                            "addresses" -> StreetLabelType.ADDRESS
                            "street_labels", "streets_polygons_labels" ->
                                if (kind in highway || kind in main) StreetLabelType.MAIN else StreetLabelType.LOCAL
                            else -> StreetLabelType.PLACE
                        }
                        for (path in parsed.paths) {
                            if (path.isEmpty()) continue
                            val points = FloatArray(path.size * 2)
                            val bounds = Envelope()
                            path.forEachIndexed { index, point ->
                                val x = point.x * factor
                                val y = point.y * factor
                                points[index * 2] = x
                                points[index * 2 + 1] = y
                                bounds.expandToInclude(x.toDouble(), y.toDouble())
                            }
                            names.insert(bounds, StreetLabel(text.lineSequence().first().take(55), label, points))
                        }
                    }
                }
            }
            geometry.build()
            names.build()
            return StreetScene(tile, geometry, names)
        }

        private fun style(name: String, attrs: Map<String, String>): StreetPaint? {
            val kind = attrs["kind"].orEmpty().removeSuffix("_link")
            return when (name) {
                "ocean", "water_polygons" -> StreetPaint.WATER
                "water_lines" -> StreetPaint.STREAM
                "land", "sites" -> if (kind in green) StreetPaint.PARK else null
                "buildings", "pier_polygons" -> StreetPaint.BUILDING
                "streets", "street_polygons" -> when {
                    attrs["rail"] in setOf("true", "1") -> StreetPaint.RAIL
                    kind in highway -> StreetPaint.HIGHWAY
                    kind in main -> StreetPaint.MAIN
                    kind in local || kind.isBlank() -> StreetPaint.LOCAL
                    kind in trail -> StreetPaint.TRACK
                    else -> null
                }
                else -> null
            }
        }
    }
}
