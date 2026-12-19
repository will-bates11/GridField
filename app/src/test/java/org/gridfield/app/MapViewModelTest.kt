package org.gridfield.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.Layer
import org.gridfield.app.data.WaypointSymbol
import org.gridfield.app.map.BaseMap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream

@RunWith(RobolectricTestRunner::class)
class MapViewModelTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val stores = mutableListOf<ViewModelStore>()

    private fun model(): MapViewModel {
        val store = ViewModelStore().also(stores::add)
        // getInstance() caches the first Application it sees, which would leak
        // storage between tests.
        return ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[MapViewModel::class.java]
    }

    /** Runs main-thread work until the background repositories have reported back. */
    private fun await(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Timed out waiting for $description")
    }

    @After
    fun clear() {
        stores.forEach(ViewModelStore::clear)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun startsWithDefaultSettingsAndCamera() {
        val model = model()
        assertEquals(MapSettings(), model.state.value.settings)
        assertEquals(MapCamera(Coordinate(42.3589f.toDouble(), (-71.0637f).toDouble()), 13.0, 0f), model.initialCamera())
    }

    @Test
    fun settingsAreRestoredByANewInstance() {
        val changed = MapSettings(basemap = BaseMap.entries.last(), grid = false, precision = 10,
            layers = setOf(Layer.PARCEL, Layer.ROAD), parcelLabels = false, detailedLabels = true,
            waypointsVisible = false, cacheOnly = true)
        model().updateSettings { changed }
        assertEquals(changed, model().state.value.settings)
    }

    @Test
    fun cameraIsRestoredByANewInstance() {
        model().saveCamera(MapCamera(Coordinate(46.8529, -121.7604), 15.5, 42f))
        val restored = model().initialCamera()
        assertEquals(46.8529, restored.point.lat, 1e-4)
        assertEquals(-121.7604, restored.point.lon, 1e-4)
        assertEquals(15.5, restored.zoom, 0.0)
        assertEquals(42f, restored.rotation, 0f)
    }

    @Test
    fun unreadableStoredSettingsFallBackToDefaults() {
        app.getSharedPreferences("gridfield", Context.MODE_PRIVATE).edit()
            .putString("basemap", "RETIRED_BASEMAP")
            .putInt("precision", 7)
            .putStringSet("layers", setOf("ROAD", "RETIRED_LAYER"))
            .commit()
        val settings = model().state.value.settings
        assertEquals(MapSettings().basemap, settings.basemap)
        assertEquals(8, settings.precision)
        assertEquals(setOf(Layer.ROAD), settings.layers)
    }

    @Test
    fun networkStateIsReflected() {
        val model = model()
        model.setNetwork(online = false, validated = false)
        assertFalse(model.state.value.online)
        model.setNetwork(online = true, validated = true)
        assertTrue(model.state.value.online && model.state.value.networkValidated)
    }

    @Test
    fun waypointsCanBeSavedEditedAndDeleted() {
        val model = model()
        model.updateSettings { it.copy(waypointsVisible = false) }
        model.saveWaypoint(null, Coordinate(46.85, -121.76), "Camp", "", WaypointSymbol.CAMP)
        await("the saved waypoint") { model.state.value.waypoints.size == 1 }
        // Saving a new waypoint makes the layer visible so it can be seen.
        assertTrue(model.state.value.settings.waypointsVisible)

        val saved = model.state.value.waypoints.single()
        model.saveWaypoint(saved, saved.point, "High camp", "Exposed", WaypointSymbol.SHELTER)
        await("the edited waypoint") { model.state.value.waypoints.singleOrNull()?.title == "High camp" }
        assertEquals(saved.id, model.state.value.waypoints.single().id)

        val reopened = model()
        await("stored waypoints to load") { reopened.state.value.waypoints.size == 1 }

        model.deleteWaypoint(model.state.value.waypoints.single())
        await("the waypoint to be deleted") { model.state.value.waypoints.isEmpty() }
    }

    @Test
    fun importAddsTheLayerAndEnablesImportedOverlays() {
        val model = model()
        model.updateSettings { it.copy(layers = emptySet()) }
        val uri = Uri.parse("content://org.gridfield.test/route.geojson")
        shadowOf(app.contentResolver).registerInputStream(uri,
            ByteArrayInputStream("""{"type":"LineString","coordinates":[[0,0],[1,1]]}""".toByteArray()))
        model.import(uri)
        await("the imported layer") { model.state.value.imports.size == 1 }
        assertEquals("route.geojson", model.state.value.imports.single().name)
        assertEquals(setOf(Layer.IMPORT), model.state.value.settings.layers)
    }

    @Test
    fun failedImportLeavesStateUnchanged() {
        val model = model()
        val uri = Uri.parse("content://org.gridfield.test/broken.geojson")
        shadowOf(app.contentResolver).registerInputStream(uri, ByteArrayInputStream("not json".toByteArray()))
        model.import(uri)
        var message: MapEvent? = null
        val job = CoroutineScope(Dispatchers.Unconfined).launch { model.events.collect { message = it } }
        await("the import failure message") { message != null }
        job.cancel()
        assertTrue(message.toString(), (message as MapEvent.Message).text.startsWith("Import failed."))
        assertTrue(model.state.value.imports.isEmpty())
    }
}
