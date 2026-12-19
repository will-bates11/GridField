package org.gridfield.app.data

import org.gridfield.app.proto.VectorTile
import org.gridfield.app.proto.VectorTile.Tile.GeomType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmVectorTest {
    private val tile = OsmTile(14, 8192, 8192)
    private val view = listOf(Area(0.0, -0.02, 0.02, 0.0))

    private fun command(id: Int, count: Int) = (id and 7) or (count shl 3)
    private fun zigzag(value: Int) = (value shl 1) xor (value shr 31)

    /** Encodes absolute vertices as one MoveTo followed by LineTo commands. */
    private fun path(points: List<Pair<Int, Int>>, from: Pair<Int, Int> = 0 to 0, close: Boolean = false): List<Int> {
        val words = mutableListOf<Int>()
        var cursor = from
        points.forEachIndexed { index, point ->
            if (index == 0) words += command(1, 1)
            if (index == 1) words += command(2, points.size - 1)
            words += zigzag(point.first - cursor.first)
            words += zigzag(point.second - cursor.second)
            cursor = point
        }
        if (close) words += command(7, 1)
        return words
    }

    private fun feature(type: GeomType, geometry: List<Int>, tags: List<Int> = emptyList()) =
        VectorTile.Tile.Feature.newBuilder().setType(type).addAllGeometry(geometry).addAllTags(tags).build()

    private fun layer(
        name: String,
        features: List<VectorTile.Tile.Feature>,
        keys: List<String> = emptyList(),
        values: List<String> = emptyList(),
        version: Int = 2
    ) = VectorTile.Tile.Layer.newBuilder().setName(name).setVersion(version).setExtent(4096)
        .addAllKeys(keys)
        .addAllValues(values.map { VectorTile.Tile.Value.newBuilder().setStringValue(it).build() })
        .addAllFeatures(features).build()

    private fun bytes(vararg layers: VectorTile.Tile.Layer) =
        VectorTile.Tile.newBuilder().addAllLayers(layers.toList()).build().toByteArray()

    private val line = path(listOf(100 to 100, 200 to 100, 200 to 300))

    @Test
    fun tileOriginProjectsToItsNorthWestCorner() {
        val origin = OsmTile(1, 1, 1).at(0.0, 0.0, 4096)
        assertEquals(0.0, origin.lat, 1e-9)
        assertEquals(0.0, origin.lon, 1e-9)
        val corner = OsmTile(1, 1, 1).at(4096.0, 4096.0, 4096)
        assertEquals(180.0, corner.lon, 1e-9)
        assertEquals(-85.0511, corner.lat, 1e-3)
    }

    @Test
    fun coveringReturnsEveryIntersectingTile() {
        val tiles = OsmTile.covering(Area(-1.0, -1.0, 1.0, 1.0), 1)
        assertEquals(setOf(OsmTile(1, 0, 0), OsmTile(1, 0, 1), OsmTile(1, 1, 0), OsmTile(1, 1, 1)), tiles.toSet())
        assertEquals(listOf(tile), OsmTile.covering(Area(0.001, -0.01, 0.01, -0.001), 14))
    }

    @Test
    fun coveringIsCappedForVeryLargeViews() {
        val tiles = OsmTile.covering(Area(-180.0, -85.0, 180.0, 85.0), 14)
        assertEquals(12, tiles.size)
        assertTrue(tiles.all { it.x in 0..16383 && it.y in 0..16383 })
    }

    @Test
    fun decodesLineGeometryFromRelativeCommands() {
        val geometry = OsmTileDecoder.geometry(feature(GeomType.LINESTRING, line), 4096)
        assertNotNull(geometry)
        assertEquals(
            listOf(listOf(OsmTileDecoder.Vertex(100, 100), OsmTileDecoder.Vertex(200, 100),
                OsmTileDecoder.Vertex(200, 300))),
            geometry!!.paths
        )
        assertEquals(100.0, geometry.bounds.minX, 0.0)
        assertEquals(300.0, geometry.bounds.maxY, 0.0)
    }

    @Test
    fun multiPointCommandCreatesOnePathPerPoint() {
        val words = listOf(command(1, 2), zigzag(5), zigzag(7), zigzag(3), zigzag(-2))
        val geometry = OsmTileDecoder.geometry(feature(GeomType.POINT, words), 4096)!!
        assertEquals(listOf(listOf(OsmTileDecoder.Vertex(5, 7)), listOf(OsmTileDecoder.Vertex(8, 5))), geometry.paths)
        assertEquals(2, geometry.shapes(tile, 4096, GeomType.POINT).size)
    }

    @Test
    fun polygonRingsGroupHolesWithTheirExterior() {
        val exterior = listOf(0 to 0, 10 to 0, 10 to 10, 0 to 10)
        val hole = listOf(2 to 2, 2 to 8, 8 to 8, 8 to 2)
        val second = listOf(20 to 20, 30 to 20, 30 to 30, 20 to 30)
        val words = path(exterior, close = true) + path(hole, exterior.last(), true) +
            path(second, hole.last(), true)
        val geometry = OsmTileDecoder.geometry(feature(GeomType.POLYGON, words), 4096)!!
        val polygons = geometry.polygonRings()
        assertEquals(listOf(2, 1), polygons.map { it.size })
        val shapes = geometry.shapes(tile, 4096, GeomType.POLYGON)
        assertEquals(2, shapes.size)
        assertEquals(2, (shapes[0] as Shape.Polygon).rings.size)
    }

    @Test
    fun holeWithoutAnExteriorIsDropped() {
        val hole = listOf(2 to 2, 2 to 8, 8 to 8, 8 to 2)
        val geometry = OsmTileDecoder.geometry(feature(GeomType.POLYGON, path(hole, close = true)), 4096)!!
        assertTrue(geometry.polygonRings().isEmpty())
    }

    @Test
    fun malformedGeometryIsRejected() {
        fun decode(words: List<Int>, type: GeomType = GeomType.LINESTRING) =
            OsmTileDecoder.geometry(feature(type, words), 4096)

        assertNull("too short", decode(listOf(command(1, 1), 0)))
        assertNull("count exceeds the remaining words", decode(listOf(command(1, 5), 0, 0, 0)))
        assertNull("zero count", decode(listOf(command(1, 0), 0, 0)))
        assertNull("unknown command", decode(listOf(command(3, 1), 0, 0)))
        assertNull("line before any move", decode(listOf(command(2, 1), 2, 2)))
        assertNull("close before any path", decode(listOf(command(7, 1), 0, 0)))
        assertNull("close with a repeat count", decode(path(listOf(0 to 0, 5 to 5, 5 to 0)) + command(7, 2)))
        assertNull("far outside the tile", decode(listOf(command(1, 1), zigzag(70_000), zigzag(0))))
    }

    @Test
    fun readsStringAndNumericProperties() {
        val built = VectorTile.Tile.Layer.newBuilder().setName("pois").setVersion(2)
            .addAllKeys(listOf("name", "level", "open", "blank"))
            .addValues(VectorTile.Tile.Value.newBuilder().setStringValue("Cafe"))
            .addValues(VectorTile.Tile.Value.newBuilder().setSintValue(-2))
            .addValues(VectorTile.Tile.Value.newBuilder().setBoolValue(true))
            .addValues(VectorTile.Tile.Value.newBuilder().setStringValue(" "))
            .build()
        val tagged = VectorTile.Tile.Feature.newBuilder().setId(-1L)
            // The last pair points past both tables and the trailing index has no value.
            .addAllTags(listOf(0, 0, 1, 1, 2, 2, 3, 3, 9, 9, 0)).build()
        assertEquals(
            mapOf("Feature ID" to "18446744073709551615", "name" to "Cafe", "level" to "-2", "open" to "true"),
            OsmTileDecoder.properties(built, tagged)
        )
    }

    @Test
    fun buildsNamedRoadFeatureInsideTheView() {
        val streets = layer("streets", listOf(feature(GeomType.LINESTRING, line, listOf(0, 0, 1, 1))),
            listOf("kind", "name"), listOf("residential", "Main St"))
        val road = OsmTileDecoder.features(bytes(streets), tile, view, setOf(Layer.ROAD)).single()
        assertEquals("osm/14/8192/8192/streets/0", road.id)
        assertEquals(Layer.ROAD, road.layer)
        assertEquals("Main St", road.title)
        assertEquals("residential", road.attributes["kind"])
        val points = (road.shapes.single() as Shape.Line).points
        assertEquals(3, points.size)
        assertTrue(points.all { it.lon in 0.0..0.022 && it.lat in -0.022..0.0 })
    }

    @Test
    fun unnamedFeaturesUseTheirKindOrLayerAsTitle() {
        val streets = layer("streets", listOf(feature(GeomType.LINESTRING, line, listOf(0, 0))),
            listOf("kind"), listOf("living_street"))
        val buildings = layer("buildings", listOf(feature(GeomType.POLYGON,
            path(listOf(0 to 0, 10 to 0, 10 to 10, 0 to 10), close = true))))
        val titles = OsmTileDecoder.features(bytes(streets, buildings), tile, view,
            setOf(Layer.ROAD, Layer.BUILDING)).associate { it.layer to it.title }
        assertEquals(mapOf(Layer.ROAD to "Living street", Layer.BUILDING to "Building"), titles)
    }

    @Test
    fun filtersRailwaysUncommonRoadsAndNonParkLand() {
        val streets = layer("streets", listOf(
            feature(GeomType.LINESTRING, line, listOf(0, 0)),
            feature(GeomType.LINESTRING, line, listOf(0, 1)),
            feature(GeomType.LINESTRING, line, listOf(0, 2)),
            feature(GeomType.LINESTRING, line, listOf(0, 3, 1, 4))
        ), listOf("kind", "rail"), listOf("rail", "taxiway", "motorway_link", "service", "true"))
        val land = layer("land", listOf(
            feature(GeomType.POLYGON, path(listOf(0 to 0, 10 to 0, 10 to 10, 0 to 10), close = true), listOf(0, 0)),
            feature(GeomType.POLYGON, path(listOf(0 to 0, 10 to 0, 10 to 10, 0 to 10), close = true), listOf(0, 1))
        ), listOf("kind"), listOf("park", "farmland"))
        val found = OsmTileDecoder.features(bytes(streets, land), tile, view, setOf(Layer.ROAD, Layer.LANDMARK))
        assertEquals(listOf("osm/14/8192/8192/streets/2", "osm/14/8192/8192/land/0"), found.map(Feature::id))
    }

    @Test
    fun skipsDisabledUnknownAndUnsupportedLayers() {
        val road = feature(GeomType.LINESTRING, line)
        val payload = bytes(layer("streets", listOf(road)), layer("streets", listOf(road), version = 1),
            layer("ocean", listOf(road)))
        assertTrue(OsmTileDecoder.features(payload, tile, view, setOf(Layer.BUILDING)).isEmpty())
        assertEquals(1, OsmTileDecoder.features(payload, tile, view, setOf(Layer.ROAD)).size)
    }

    @Test
    fun skipsFeaturesOutsideTheView() {
        val payload = bytes(layer("streets", listOf(feature(GeomType.LINESTRING, line))))
        val elsewhere = listOf(Area(0.015, -0.02, 0.02, -0.015))
        assertTrue(OsmTileDecoder.features(payload, tile, elsewhere, setOf(Layer.ROAD)).isEmpty())
    }

    @Test
    fun rejectsBytesThatAreNotAVectorTile() {
        assertThrows(Exception::class.java) {
            OsmTileDecoder.features(byteArrayOf(0x1A, 0x7F, 0x01), tile, view, setOf(Layer.ROAD))
        }
    }
}
