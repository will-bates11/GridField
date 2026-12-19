package org.gridfield.app.data

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoJsonTest {
    private fun parse(json: String, parcelLabels: Boolean = false) =
        GeoJson.features(JSONObject(json), Layer.IMPORT, "file.geojson", "Fallback", parcelLabels = parcelLabels)

    @Test
    fun readsPointFeatureWithNameAndId() {
        val features = parse("""
            {"type":"FeatureCollection","features":[
              {"type":"Feature","id":"a1","properties":{"Name":"Camp","elevation":1200,"empty":null},
               "geometry":{"type":"Point","coordinates":[-71.5,42.25,300]}}
            ]}
        """)
        val feature = features.single()
        assertEquals("file.geojson/a1", feature.id)
        assertEquals("Camp", feature.title)
        assertEquals(Layer.IMPORT, feature.layer)
        assertEquals(mapOf("Name" to "Camp", "elevation" to "1200"), feature.attributes)
        assertEquals(listOf(Shape.Pin(Coordinate(42.25, -71.5))), feature.shapes)
    }

    @Test
    fun usesIndexAndFallbackNameWhenIdAndNameAreMissing() {
        val feature = parse("""
            {"type":"Feature","geometry":{"type":"LineString","coordinates":[[0,0],[1,1]]}}
        """).single()
        assertEquals("file.geojson/0", feature.id)
        assertEquals("Fallback", feature.title)
        assertEquals(listOf(Shape.Line(listOf(Coordinate(0.0, 0.0), Coordinate(1.0, 1.0)))), feature.shapes)
    }

    @Test
    fun acceptsBareGeometryAsTheRoot() {
        val feature = parse("""{"type":"MultiPoint","coordinates":[[1,2],[3,4]]}""").single()
        assertEquals(listOf(Shape.Pin(Coordinate(2.0, 1.0)), Shape.Pin(Coordinate(4.0, 3.0))), feature.shapes)
    }

    @Test
    fun polygonKeepsHolesAndDropsTheClosingVertex() {
        val feature = parse("""
            {"type":"Polygon","coordinates":[
              [[0,0],[10,0],[10,10],[0,10],[0,0]],
              [[2,2],[2,4],[4,4],[2,2]]
            ]}
        """).single()
        val polygon = feature.shapes.single() as Shape.Polygon
        assertEquals(2, polygon.rings.size)
        assertEquals(4, polygon.rings[0].size)
        assertEquals(3, polygon.rings[1].size)
    }

    @Test
    fun multiGeometriesAndCollectionsAreFlattened() {
        val feature = parse("""
            {"type":"GeometryCollection","geometries":[
              {"type":"MultiLineString","coordinates":[[[0,0],[1,1]],[[2,2],[3,3]]]},
              {"type":"MultiPolygon","coordinates":[[[[0,0],[1,0],[1,1],[0,0]]],[[[5,5],[6,5],[6,6],[5,5]]]]},
              {"type":"GeometryCollection","geometries":[{"type":"Point","coordinates":[9,9]}]}
            ]}
        """).single()
        assertEquals(2, feature.shapes.count { it is Shape.Line })
        assertEquals(2, feature.shapes.count { it is Shape.Polygon })
        assertEquals(1, feature.shapes.count { it is Shape.Pin })
    }

    @Test
    fun degenerateGeometryProducesNoFeature() {
        assertTrue(parse("""{"type":"LineString","coordinates":[[0,0]]}""").isEmpty())
        assertTrue(parse("""{"type":"Polygon","coordinates":[[[0,0],[1,1],[0,0]]]}""").isEmpty())
        assertTrue(parse("""{"type":"Feature","geometry":null}""").isEmpty())
    }

    @Test
    fun parcelTitleComesFromTheParcelNumber() {
        val json = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"APN":"12-34","name":"Ignored"},
               "geometry":{"type":"Point","coordinates":[0,0]}},
              {"type":"Feature","properties":{"name":"No number"},
               "geometry":{"type":"Point","coordinates":[1,1]}}
            ]}
        """
        val titles = parse(json, parcelLabels = true).map(Feature::title)
        assertEquals(listOf("Parcel 12-34", "Fallback"), titles)
    }

    @Test
    fun rejectsUnsupportedGeometryTypes() {
        assertThrows(IllegalArgumentException::class.java) {
            parse("""{"type":"Circle","coordinates":[0,0]}""")
        }
    }

    @Test
    fun rejectsCoordinatesOutsideTheGlobe() {
        assertThrows(IllegalArgumentException::class.java) {
            parse("""{"type":"Point","coordinates":[0,95]}""")
        }
    }

    @Test
    fun rejectsMalformedCoordinates() {
        assertThrows(JSONException::class.java) { parse("""{"type":"Point","coordinates":[1]}""") }
        assertThrows(JSONException::class.java) { parse("""{"type":"Point","coordinates":["a","b"]}""") }
        assertThrows(IllegalArgumentException::class.java) { parse("""{"type":"Point"}""") }
    }

    @Test
    fun rejectsDeeplyNestedGeometryCollections() {
        val nested = (0..40).fold("""{"type":"Point","coordinates":[0,0]}""") { inner, _ ->
            """{"type":"GeometryCollection","geometries":[$inner]}"""
        }
        assertThrows(IllegalArgumentException::class.java) { parse(nested) }
    }
}
