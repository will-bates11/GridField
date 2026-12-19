package org.gridfield.app.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.gridfield.app.proto.VectorTile
import org.locationtech.jts.geom.Envelope
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.math.tan

internal class OsmVectorRepository(context: Context) {
    private val store = OsmTileStore(context)

    suspend fun load(areas: List<Area>, zoom: Double, layers: Set<Layer>, offline: Boolean): LayerResult =
        withContext(Dispatchers.Default) {
            val enabled = layers.filter { zoom >= if (it == Layer.BUILDING) 15.0 else 13.0 }.toSet()
            val notes = mutableListOf<String>()
            if (layers.size != enabled.size) {
                notes += if (enabled.isEmpty()) "Zoom in for OSM details" else "Zoom in for buildings"
            }
            if (enabled.isEmpty()) return@withContext LayerResult(notes = notes)
            // Shortbread publishes tiles through z14. Read only intersecting tiles and
            // filter their geometry to the small visible area before making map overlays.
            val tileZoom = zoom.toInt().coerceIn(13, 14)
            val tiles = areas.flatMap { OsmTile.covering(it, tileZoom) }.distinct().take(12)
            val results = coroutineScope {
                tiles.map { tile -> async { loadTile(tile, areas, enabled, offline) } }.awaitAll()
            }
            if (results.any { it == null }) {
                notes += if (offline) {
                    if (results.all { it == null }) "No cached OSM data here" else "Some OSM tiles are uncached"
                } else "Some OpenStreetMap detail is unavailable"
            }
            if (results.filterNotNull().any { it.cached } && !offline) notes += "Using cached OSM data"
            val byLayer = results.filterNotNull().flatMap { it.features }.groupBy(Feature::layer)
            if (byLayer.values.any { it.size > MAX_FEATURES_PER_LAYER }) notes += "OSM feature limit reached · zoom in"
            val features = byLayer.values.flatMap { it.take(MAX_FEATURES_PER_LAYER) }
            LayerResult(features, notes)
        }

    private suspend fun loadTile(
        tile: OsmTile, areas: List<Area>, enabled: Set<Layer>, offline: Boolean
    ): DecodedTile? {
        val payload = store.tile(tile, offline) ?: return null
        return try {
            DecodedTile(OsmTileDecoder.features(payload.bytes, tile, areas, enabled), payload.cached)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            null
        }
    }

    private data class DecodedTile(val features: List<Feature>, val cached: Boolean)

    private companion object {
        const val MAX_FEATURES_PER_LAYER = 650
    }
}

internal data class OsmTile(val z: Int, val x: Int, val y: Int) {
    private val width get() = (1 shl z).toDouble()

    fun boundsInTile(view: Area, extent: Int) = Envelope(
        (tileX(view.west, width) - x) * extent, (tileX(view.east, width) - x) * extent,
        (tileY(view.north, width) - y) * extent, (tileY(view.south, width) - y) * extent
    )

    fun at(x: Double, y: Double, extent: Int): Coordinate {
        val worldX = (this.x + x / extent) / width
        val worldY = (this.y + y / extent) / width
        return Coordinate(Math.toDegrees(atan(sinh(PI * (1 - 2 * worldY)))),
            (worldX * 360 - 180).coerceIn(-180.0, 180.0))
    }

    companion object {
        fun covering(view: Area, z: Int): List<OsmTile> {
            val width = (1 shl z).toDouble()
            val max = width.toInt() - 1
            val cols = tileX(view.west, width).toInt().coerceIn(0, max)..
                tileX(view.east, width).toInt().coerceIn(0, max)
            val rows = tileY(view.north, width).toInt().coerceIn(0, max)..
                tileY(view.south, width).toInt().coerceIn(0, max)
            return sequence {
                for (x in cols) for (y in rows) yield(OsmTile(z, x, y))
            }.take(12).toList()
        }

        private fun tileX(lon: Double, width: Double) = (lon + 180.0) / 360.0 * width
        private fun tileY(lat: Double, width: Double) =
            (1.0 - asinh(tan(Math.toRadians(lat.coerceIn(-85.05113, 85.05113)))) / PI) / 2.0 * width
    }
}

internal object OsmTileDecoder {
    private val layers = mapOf(
        "buildings" to Layer.BUILDING, "streets" to Layer.ROAD, "street_polygons" to Layer.ROAD,
        "street_labels" to Layer.ROAD, "pois" to Layer.LANDMARK, "place_labels" to Layer.LANDMARK,
        "water_polygons" to Layer.LANDMARK, "water_polygons_labels" to Layer.LANDMARK,
        "water_lines" to Layer.LANDMARK, "water_lines_labels" to Layer.LANDMARK,
        "sites" to Layer.LANDMARK, "land" to Layer.LANDMARK
    )
    private val parkLand = setOf("park", "nature_reserve", "garden", "playground", "recreation_ground",
        "national_park", "village_green", "recreation", "golf_course", "forest")
    private val commonRoads = setOf("motorway", "trunk", "primary", "secondary", "tertiary",
        "unclassified", "residential", "service", "living_street", "pedestrian", "track",
        "footway", "path", "bridleway", "cycleway", "steps", "road")

    fun features(bytes: ByteArray, tile: OsmTile, view: List<Area>, enabled: Set<Layer>): List<Feature> {
        val decoded = VectorTile.Tile.parseFrom(bytes)
        return decoded.layersList.flatMap { layer ->
            val group = layers[layer.name] ?: return@flatMap emptyList()
            if (group !in enabled || layer.version != 2 || layer.extent !in 1..65536) return@flatMap emptyList()
            val extent = layer.extent
            val envelopes = view.map { tile.boundsInTile(it, extent) }
            layer.featuresList.asSequence().withIndex().mapNotNull { (index, feature) ->
                val geometry = geometry(feature, extent) ?: return@mapNotNull null
                if (envelopes.none { it.intersects(geometry.bounds) }) return@mapNotNull null
                val properties = properties(layer, feature)
                val kind = properties["kind"].orEmpty()
                if (layer.name == "land" && kind !in parkLand) return@mapNotNull null
                if (group == Layer.ROAD && (properties["rail"] in setOf("true", "1") ||
                        kind.isNotBlank() && kind.removeSuffix("_link") !in commonRoads)
                ) return@mapNotNull null
                val shapes = geometry.shapes(tile, extent, feature.type)
                if (shapes.isEmpty()) return@mapNotNull null
                val name = properties["name"] ?: properties["name_en"] ?: properties["ref"]
                val title = name ?: when {
                    group == Layer.BUILDING -> "Building"
                    kind.isNotBlank() -> kind.replace('_', ' ').replaceFirstChar(Char::uppercase)
                    group == Layer.ROAD -> "Road"
                    else -> "OSM landmark"
                }
                Feature("osm/${tile.z}/${tile.x}/${tile.y}/${layer.name}/$index", group, "OpenStreetMap",
                    title, properties + listOfNotNull(name?.let { "name" to it }).toMap(), shapes)
            }.take(850).toList()
        }
    }

    internal fun properties(layer: VectorTile.Tile.Layer, feature: VectorTile.Tile.Feature) = buildMap {
        if (feature.hasId()) put("Feature ID", java.lang.Long.toUnsignedString(feature.id))
        for (i in 0 until feature.tagsCount - 1 step 2) {
            val key = layer.keysList.getOrNull(feature.getTags(i)) ?: continue
            val value = layer.valuesList.getOrNull(feature.getTags(i + 1)) ?: continue
            val text = when {
                value.hasStringValue() -> value.stringValue
                value.hasFloatValue() -> value.floatValue.toString()
                value.hasDoubleValue() -> value.doubleValue.toString()
                value.hasIntValue() -> value.intValue.toString()
                value.hasUintValue() -> java.lang.Long.toUnsignedString(value.uintValue)
                value.hasSintValue() -> value.sintValue.toString()
                value.hasBoolValue() -> value.boolValue.toString()
                else -> null
            }
            if (!text.isNullOrBlank()) put(key, text)
        }
    }

    internal data class Vertex(val x: Long, val y: Long)
    internal data class Geometry(val bounds: Envelope, val paths: List<List<Vertex>>) {
        fun shapes(tile: OsmTile, extent: Int, type: VectorTile.Tile.GeomType): List<Shape> {
            fun project(v: Vertex) = tile.at(v.x.toDouble(), v.y.toDouble(), extent)
            return when (type) {
                VectorTile.Tile.GeomType.POINT -> paths.flatten().map { Shape.Pin(project(it)) }
                VectorTile.Tile.GeomType.LINESTRING -> paths.filter { it.size >= 2 }.map { Shape.Line(it.map(::project)) }
                VectorTile.Tile.GeomType.POLYGON -> {
                    polygonRings().map { polygon -> Shape.Polygon(polygon.map { it.map(::project) }) }
                }
                else -> emptyList()
            }
        }
        fun polygonRings(): List<List<List<Vertex>>> {
            val polygons = mutableListOf<MutableList<List<Vertex>>>()
            paths.filter { it.size >= 3 }.forEach { path ->
                // Tile Y increases downwards. Clockwise rings are exteriors.
                var previous = path.last()
                var area = 0.0
                for (vertex in path) {
                    area += previous.x.toDouble() * vertex.y - vertex.x.toDouble() * previous.y
                    previous = vertex
                }
                if (area > 0) polygons.add(mutableListOf(path))
                else if (area < 0) polygons.lastOrNull()?.add(path)
            }
            return polygons
        }

    }

    internal fun geometry(feature: VectorTile.Tile.Feature, extent: Int): Geometry? {
        val words = feature.geometryList
        // Shortbread can encode all building footprints in a tile as one multipolygon.
        val maxCommands = if (feature.type == VectorTile.Tile.GeomType.POLYGON) 750_000 else 100_000
        if (words.size !in 3..maxCommands) return null
        val bounds = Envelope()
        val paths = mutableListOf<MutableList<Vertex>>()
        var x = 0L
        var y = 0L
        var offset = 0
        val max = 16L * extent
        while (offset < words.size) {
            val header = words[offset++]
            val count = header ushr 3
            when (header and 7) {
                1, 2 -> {
                    if (count == 0 || count > (words.size - offset) / 2) return null
                    repeat(count) { index ->
                        x += unzigzag(words[offset++])
                        y += unzigzag(words[offset++])
                        if (x !in -max..max || y !in -max..max) return null
                        if ((header and 7) == 1 && (index == 0 || feature.type == VectorTile.Tile.GeomType.POINT)) {
                            paths.add(mutableListOf())
                        }
                        val path = paths.lastOrNull() ?: return null
                        path.add(Vertex(x, y))
                        bounds.expandToInclude(x.toDouble(), y.toDouble())
                    }
                }
                7 -> if (count != 1 || paths.lastOrNull() == null) return null
                else -> return null
            }
        }
        return if (bounds.isNull) null else Geometry(bounds, paths)
    }

    private fun unzigzag(value: Int) = (value ushr 1) xor -(value and 1)
}
