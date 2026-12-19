package org.gridfield.app.data

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ImportRepositoryTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val repo = ImportRepository(app)

    private fun import(name: String, bytes: ByteArray): ImportedLayer {
        val uri = Uri.parse("content://org.gridfield.test/$name")
        shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream(bytes))
        return runBlocking { repo.add(uri) }
    }

    private fun import(name: String, text: String) = import(name, text.toByteArray())
    private fun stored() = runBlocking { ImportRepository(app).list() }

    private fun kml(body: String) =
        """<?xml version="1.0" encoding="UTF-8"?><kml xmlns="http://www.opengis.net/kml/2.2"><Document>$body</Document></kml>"""

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val pointKml = kml("<Placemark><name>Camp</name><Point><coordinates>-71.5,42.25,300</coordinates></Point></Placemark>")

    @Test
    fun readsKmlPointLineAndPolygonWithHole() {
        val layer = import("shapes.kml", kml("""
            <Placemark><name>Camp</name><Point><coordinates>-71.5,42.25,300</coordinates></Point></Placemark>
            <Placemark><name>Trail</name><LineString><coordinates>
                -71.5,42.25 -71.4,42.30
                -71.3,42.35
            </coordinates></LineString></Placemark>
            <Placemark><name>Lake</name><Polygon>
                <outerBoundaryIs><LinearRing><coordinates>0,0 10,0 10,10 0,10 0,0</coordinates></LinearRing></outerBoundaryIs>
                <innerBoundaryIs><LinearRing><coordinates>2,2 2,4 4,4 2,2</coordinates></LinearRing></innerBoundaryIs>
            </Polygon></Placemark>
        """))
        assertEquals("shapes.kml", layer.name)
        assertEquals(listOf("Camp", "Trail", "Lake"), layer.features.map(Feature::title))
        assertTrue(layer.features.all { it.layer == Layer.IMPORT })
        assertEquals(listOf(Shape.Pin(Coordinate(42.25, -71.5))), layer.features[0].shapes)
        assertEquals(3, (layer.features[1].shapes.single() as Shape.Line).points.size)
        val polygon = layer.features[2].shapes.single() as Shape.Polygon
        assertEquals(listOf(4, 3), polygon.rings.map { it.size })
    }

    @Test
    fun readsMultiGeometryAndExtendedData() {
        val feature = import("data.kml", kml("""
            <Placemark>
                <description><![CDATA[<b>Steep</b> section]]></description>
                <ExtendedData>
                    <Data name="surface"><value>gravel</value></Data>
                    <SchemaData><SimpleData name="length">12.5</SimpleData></SchemaData>
                </ExtendedData>
                <MultiGeometry>
                    <Point><coordinates>1,2</coordinates></Point>
                    <LineString><coordinates>1,2 3,4</coordinates></LineString>
                </MultiGeometry>
            </Placemark>
        """)).features.single()
        assertEquals("data.kml", feature.title)
        assertEquals(mapOf("Description" to "Steep  section", "surface" to "gravel", "length" to "12.5"),
            feature.attributes)
        assertEquals(listOf(Shape.Pin(Coordinate(2.0, 1.0)),
            Shape.Line(listOf(Coordinate(2.0, 1.0), Coordinate(4.0, 3.0)))), feature.shapes)
    }

    @Test
    fun skipsPlacemarksWithoutUsableGeometry() {
        val layer = import("mixed.kml", kml("""
            <Placemark><name>Empty</name></Placemark>
            <Placemark><name>Short line</name><LineString><coordinates>1,2</coordinates></LineString></Placemark>
            <Placemark><name>Kept</name><Point><coordinates>1,2</coordinates></Point></Placemark>
        """))
        assertEquals(listOf("Kept"), layer.features.map(Feature::title))
    }

    @Test
    fun rejectsFilesWithNoGeometry() {
        assertThrows(IllegalArgumentException::class.java) {
            import("empty.kml", kml("<Placemark><name>Nothing</name></Placemark>"))
        }
        assertTrue(stored().isEmpty())
    }

    @Test
    fun rejectsTruncatedKml() {
        assertThrows(Exception::class.java) {
            import("cut.kml", pointKml.substringBefore("</coordinates>"))
        }
        assertTrue(stored().isEmpty())
    }

    @Test
    fun rejectsNonNumericAndOutOfRangeCoordinates() {
        assertThrows(IllegalArgumentException::class.java) {
            import("text.kml", kml("<Placemark><Point><coordinates>east,north</coordinates></Point></Placemark>"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            import("range.kml", kml("<Placemark><Point><coordinates>10,95</coordinates></Point></Placemark>"))
        }
        assertTrue(stored().isEmpty())
    }

    @Test
    fun rejectsUnsupportedFileTypes() {
        assertThrows(IllegalStateException::class.java) { import("notes.txt", "hello") }
        assertThrows(IllegalStateException::class.java) { import("noextension", pointKml) }
    }

    @Test
    fun readsGeoJsonWithByteOrderMark() {
        val layer = import("points.geojson",
            "\uFEFF" + """{"type":"Feature","properties":{"name":"Summit"},"geometry":{"type":"Point","coordinates":[7,46]}}""")
        assertEquals("Summit", layer.features.single().title)
    }

    @Test
    fun kmzPrefersDocKmlOverOtherDocuments() {
        val other = kml("<Placemark><name>Other</name><Point><coordinates>1,1</coordinates></Point></Placemark>")
        val layer = import("trip.kmz", zip("files/other.kml" to other.toByteArray(), "icon.png" to ByteArray(64),
            "doc.kml" to pointKml.toByteArray()))
        assertEquals(listOf("Camp"), layer.features.map(Feature::title))
    }

    @Test
    fun kmzFallsBackToTheFirstKmlDocument() {
        val layer = import("trip.kmz", zip("icon.png" to ByteArray(64), "layers/a.KML" to pointKml.toByteArray()))
        assertEquals(listOf("Camp"), layer.features.map(Feature::title))
    }

    @Test
    fun kmzWithoutKmlIsRejected() {
        assertThrows(IllegalStateException::class.java) { import("empty.kmz", zip("readme.txt" to ByteArray(8))) }
    }

    @Test
    fun kmzWithTooManyEntriesIsRejected() {
        val entries = (0..256).map { "file$it.txt" to ByteArray(1) }.toTypedArray()
        assertThrows(IllegalStateException::class.java) { import("many.kmz", zip(*entries)) }
    }

    @Test
    fun kmzOverTheUnpackedSizeLimitIsRejected() {
        // Thirteen megabytes of zeros compress to a few kilobytes.
        val bomb = zip("padding.bin" to ByteArray(13 * 1024 * 1024), "doc.kml" to pointKml.toByteArray())
        assertTrue(bomb.size < 1024 * 1024)
        assertThrows(IllegalArgumentException::class.java) { import("bomb.kmz", bomb) }
    }

    @Test
    fun fileOverTheSizeLimitIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            import("huge.geojson", ByteArray(12 * 1024 * 1024 + 1) { ' '.code.toByte() })
        }
    }

    private fun multiPoint(count: Int) = buildString {
        append("""{"type":"FeatureCollection","features":[""")
        repeat(count) { index ->
            if (index > 0) append(',')
            append("""{"type":"Feature","geometry":{"type":"Point","coordinates":[0,0]}}""")
        }
        append("]}")
    }

    @Test
    fun enforcesTheFeatureLimit() {
        assertEquals(3500, import("limit.geojson", multiPoint(3500)).features.size)
        assertThrows(IllegalArgumentException::class.java) { import("over.geojson", multiPoint(3501)) }
    }

    @Test
    fun enforcesTheVertexLimit() {
        fun line(vertices: Int) = """{"type":"LineString","coordinates":[""" +
            (0 until vertices).joinToString(",") { "[0,0]" } + "]}"
        assertEquals(1, import("limit.geojson", line(100_000)).features.size)
        assertThrows(IllegalArgumentException::class.java) { import("over.geojson", line(100_001)) }
    }

    @Test
    fun importedFilesAreStoredAndListedAgain() {
        val first = import("first.kml", pointKml)
        val second = import("second.geojson", """{"type":"Point","coordinates":[1,2]}""")
        val listed = stored()
        assertEquals(setOf(first, second), listed.toSet())
        assertEquals(2, listed.map(ImportedLayer::id).distinct().size)
    }

    @Test
    fun longNamesAreShortenedButKeepTheirExtension() {
        val layer = import("x".repeat(150) + ".geojson", """{"type":"Point","coordinates":[1,2]}""")
        assertEquals("x".repeat(85) + ".geojson", layer.name)
        assertEquals(listOf(layer), stored())
    }
}
