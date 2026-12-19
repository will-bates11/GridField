package org.gridfield.app.data

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
class WaypointRepositoryTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val repo = WaypointRepository(app)
    private val camp = Coordinate(46.8529, -121.7604)

    @After
    fun close() = repo.close()

    private fun save(id: String? = null, point: Coordinate = camp, title: String = "Camp", notes: String = "",
        symbol: WaypointSymbol = WaypointSymbol.CAMP) = runBlocking { repo.save(id, point, title, notes, symbol) }

    private fun list() = runBlocking { repo.list() }

    @Test
    fun savedWaypointsAreListedNewestFirst() {
        save(title = "First", notes = "Flat ground")
        save(point = Coordinate(-33.5, 151.25), title = "Second", symbol = WaypointSymbol.WATER)
        val points = list()
        assertEquals(listOf("Second", "First"), points.map(Waypoint::title))
        assertEquals(Coordinate(-33.5, 151.25), points[0].point)
        assertEquals(WaypointSymbol.WATER, points[0].symbol)
        assertEquals("Flat ground", points[1].notes)
        assertEquals(2, points.map(Waypoint::id).distinct().size)
    }

    @Test
    fun titleAndNotesAreTrimmedAndBounded() {
        save(title = "  " + "t".repeat(120) + "  ", notes = " " + "n".repeat(1500))
        val saved = list().single()
        assertEquals("t".repeat(80), saved.title)
        assertEquals("n".repeat(1000), saved.notes)
    }

    @Test
    fun blankTitleFallsBackToTheSymbolName() {
        save(title = "   ", symbol = WaypointSymbol.FIRST_AID)
        assertEquals("First aid", list().single().title)
    }

    @Test
    fun textIsStoredVerbatim() {
        val title = "Robert'); DROP TABLE waypoints;--"
        save(title = title, notes = "line one\nline \"two\"")
        val saved = list().single()
        assertEquals(title, saved.title)
        assertEquals("line one\nline \"two\"", saved.notes)
    }

    @Test
    fun savingWithAnIdUpdatesThatWaypoint() {
        save(title = "Keep")
        save(title = "Old")
        val target = list().first { it.title == "Old" }
        save(id = target.id, point = Coordinate(1.0, 2.0), title = "New", notes = "moved", symbol = WaypointSymbol.HAZARD)
        val points = list()
        assertEquals(2, points.size)
        assertEquals(Waypoint(target.id, Coordinate(1.0, 2.0), "New", "moved", WaypointSymbol.HAZARD),
            points.first { it.id == target.id })
        assertTrue(points.any { it.title == "Keep" })
    }

    @Test
    fun updatingAMissingWaypointFails() {
        assertThrows(IllegalStateException::class.java) { save(id = "missing") }
        assertTrue(list().isEmpty())
    }

    @Test
    fun deleteRemovesOnlyTheNamedWaypoint() {
        save(title = "Keep")
        save(title = "Remove")
        val target = list().first { it.title == "Remove" }
        runBlocking { repo.delete(target.id) }
        runBlocking { repo.delete("missing") }
        assertEquals(listOf("Keep"), list().map(Waypoint::title))
    }

    @Test
    fun waypointsSurviveReopeningTheDatabase() {
        save(title = "Persisted")
        repo.close()
        val reopened = WaypointRepository(app)
        try {
            assertEquals(listOf("Persisted"), runBlocking { reopened.list() }.map(Waypoint::title))
        } finally {
            reopened.close()
        }
    }

    @Test
    fun unknownSymbolNamesReadAsPins() {
        assertEquals(WaypointSymbol.PIN, WaypointSymbol.read("RETIRED_SYMBOL"))
        assertEquals(WaypointSymbol.VIEWPOINT, WaypointSymbol.read("VIEWPOINT"))
    }

    @Test
    fun exportWritesGeoJsonThatReadsBackAsTheSamePoints() {
        save(title = "Summit", notes = "Windy", symbol = WaypointSymbol.VIEWPOINT)
        save(point = Coordinate(-33.5, 151.25), title = "Spring", symbol = WaypointSymbol.WATER)
        val points = list()
        val uri = Uri.parse("content://org.gridfield.test/export.geojson")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, output)
        runBlocking { repo.export(uri, points) }

        val document = JSONObject(output.toString("UTF-8"))
        assertEquals("FeatureCollection", document.getString("type"))
        val first = document.getJSONArray("features").getJSONObject(0)
        assertEquals(points[0].id, first.getString("id"))
        assertEquals("WATER", first.getJSONObject("properties").getString("symbol"))

        val features = GeoJson.features(document, Layer.IMPORT, "export", "Waypoint")
        assertEquals(points.map(Waypoint::title), features.map(Feature::title))
        assertEquals(points.map { listOf(Shape.Pin(it.point)) }, features.map(Feature::shapes))
        assertEquals("Windy", features[1].attributes["notes"])
    }

    @Test
    fun exportFailsWhenTheDestinationCannotBeOpened() {
        save()
        val uri = Uri.parse("content://org.gridfield.test/unwritable.geojson")
        assertThrows(Exception::class.java) { runBlocking { repo.export(uri, list()) } }
    }
}
