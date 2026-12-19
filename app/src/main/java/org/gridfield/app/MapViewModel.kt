package org.gridfield.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.gridfield.app.data.Area
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.ImportRepository
import org.gridfield.app.data.ImportedLayer
import org.gridfield.app.data.Layer
import org.gridfield.app.data.LayerResult
import org.gridfield.app.data.MapRepository
import org.gridfield.app.data.Waypoint
import org.gridfield.app.data.WaypointRepository
import org.gridfield.app.data.WaypointSymbol
import org.gridfield.app.map.BaseMap

internal data class MapSettings(
    val basemap: BaseMap = BaseMap.STREET,
    val grid: Boolean = true,
    val precision: Int = 8,
    val layers: Set<Layer> = setOf(Layer.IMPORT),
    val parcelLabels: Boolean = true,
    val detailedLabels: Boolean = false,
    val waypointsVisible: Boolean = true,
    val cacheOnly: Boolean = false
)

internal data class MapState(
    val settings: MapSettings,
    val online: Boolean = true,
    val networkValidated: Boolean = false,
    val parcel: LayerResult = LayerResult(),
    val osm: LayerResult = LayerResult(),
    val imports: List<ImportedLayer> = emptyList(),
    val waypoints: List<Waypoint> = emptyList(),
    val loading: Boolean = false
)

internal data class MapCamera(val point: Coordinate, val zoom: Double, val rotation: Float)
internal data class Viewport(val areas: List<Area>, val zoom: Double)

internal sealed interface MapEvent {
    data class Message(val text: String) : MapEvent
    data class Imported(val layer: ImportedLayer) : MapEvent
}

internal class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("gridfield", Context.MODE_PRIVATE)
    private val repo = MapRepository(application)
    private val importRepo = ImportRepository(application)
    private val waypointRepo = WaypointRepository(application)
    private val waypointOperations = Mutex()
    private val mutableState = MutableStateFlow(MapState(readSettings()))
    val state = mutableState.asStateFlow()
    private val eventChannel = Channel<MapEvent>(Channel.BUFFERED)
    val events = eventChannel.receiveAsFlow()
    private var viewport: Viewport? = null
    private var fetch: Job? = null
    private val initialImports = viewModelScope.launch {
        val imports = importRepo.list()
        mutableState.update { it.copy(imports = imports) }
    }

    init {
        waypointOperation {
            reloadWaypoints()
        }
    }

    fun initialCamera() = MapCamera(
        Coordinate(prefs.getFloat("latitude", 42.3589f).toDouble(),
            prefs.getFloat("longitude", -71.0637f).toDouble()),
        prefs.getFloat("zoom", 13.0f).toDouble(),
        prefs.getFloat("rotation", 0f)
    )

    fun saveCamera(camera: MapCamera) {
        prefs.edit().putFloat("latitude", camera.point.lat.toFloat())
            .putFloat("longitude", camera.point.lon.toFloat()).putFloat("zoom", camera.zoom.toFloat())
            .putFloat("rotation", camera.rotation).apply()
    }

    fun updateSettings(change: (MapSettings) -> MapSettings) {
        val old = state.value.settings
        val updated = change(old)
        if (updated == old) return
        prefs.edit().putString("basemap", updated.basemap.name).putBoolean("grid", updated.grid)
            .putInt("precision", updated.precision)
            .putStringSet("layers", updated.layers.map(Layer::name).toSet())
            .putBoolean("parcelLabels", updated.parcelLabels).putBoolean("detailedLabels", updated.detailedLabels)
            .putBoolean("waypointsVisible", updated.waypointsVisible)
            .putBoolean("cacheOnly", updated.cacheOnly).apply()
        mutableState.update { it.copy(
            settings = updated,
            parcel = if (Layer.PARCEL in updated.layers) it.parcel else LayerResult(),
            osm = if (OSM_LAYERS.any(updated.layers::contains)) it.osm else LayerResult()
        ) }
        if (old.layers != updated.layers || old.cacheOnly != updated.cacheOnly) refresh()
    }

    fun setNetwork(online: Boolean, validated: Boolean) {
        val previous = state.value
        if (previous.online == online && previous.networkValidated == validated) return
        mutableState.update { it.copy(online = online, networkValidated = validated) }
        if (previous.online != online) refresh()
    }

    fun updateViewport(view: Viewport) {
        if (viewport == view) return
        viewport = view
        refresh()
    }

    fun import(uri: Uri) {
        viewModelScope.launch {
            initialImports.join()
            try {
                val imported = importRepo.add(uri)
                mutableState.update { it.copy(imports = it.imports + imported) }
                updateSettings { it.copy(layers = it.layers + Layer.IMPORT) }
                eventChannel.send(MapEvent.Imported(imported))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val message = error.message?.take(150)?.ifBlank { null } ?: "Invalid or unreadable file."
                eventChannel.send(MapEvent.Message("Import failed. $message"))
            }
        }
    }

    fun saveWaypoint(existing: Waypoint?, point: Coordinate, title: String, notes: String, symbol: WaypointSymbol) {
        waypointOperation {
            waypointRepo.save(existing?.id, point, title, notes, symbol)
            reloadWaypoints()
            if (existing == null) updateSettings { it.copy(waypointsVisible = true) }
            eventChannel.send(MapEvent.Message(if (existing == null) "Waypoint saved" else "Waypoint updated"))
        }
    }

    fun deleteWaypoint(waypoint: Waypoint) {
        waypointOperation {
            waypointRepo.delete(waypoint.id)
            reloadWaypoints()
            eventChannel.send(MapEvent.Message("Waypoint deleted"))
        }
    }

    fun exportWaypoints(uri: Uri) {
        waypointOperation {
            val points = waypointRepo.list()
            waypointRepo.export(uri, points)
            eventChannel.send(MapEvent.Message("Exported ${points.size} waypoints"))
        }
    }

    private suspend fun reloadWaypoints() {
        val points = waypointRepo.list()
        mutableState.update { it.copy(waypoints = points) }
    }

    private fun waypointOperation(operation: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                waypointOperations.withLock { operation() }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                eventChannel.send(MapEvent.Message("Waypoint operation failed. Please try again."))
            }
        }
    }

    override fun onCleared() {
        waypointRepo.close()
        super.onCleared()
    }

    private fun refresh() {
        val view = viewport ?: return
        val snapshot = state.value
        val requested = snapshot.settings.layers
        val osmLayers = requested.intersect(OSM_LAYERS)
        val parcels = Layer.PARCEL in requested
        val offline = snapshot.settings.cacheOnly || !snapshot.online
        fetch?.cancel()
        if (!parcels && osmLayers.isEmpty()) {
            mutableState.update { it.copy(loading = false) }
            return
        }
        val willLoad = !offline && (parcels && view.zoom >= 15 || osmLayers.isNotEmpty() && view.zoom >= 13)
        mutableState.update { it.copy(loading = willLoad) }
        fetch = viewModelScope.launch {
            coroutineScope {
                val parcel = async { if (parcels) repo.parcels(view.areas, view.zoom, offline) else LayerResult() }
                val osm = async { if (osmLayers.isNotEmpty()) repo.osm(view.areas, view.zoom, osmLayers, offline) else LayerResult() }
                // Report a completed layer even if another provider is still responding.
                launch { val result = parcel.await(); mutableState.update { it.copy(parcel = result) } }
                launch { val result = osm.await(); mutableState.update { it.copy(osm = result) } }
            }
            mutableState.update { it.copy(loading = false) }
        }
    }

    private fun readSettings(): MapSettings {
        val defaults = MapSettings()
        val names = prefs.getStringSet("layers", null)
        return MapSettings(
            basemap = BaseMap.entries.firstOrNull { it.name == prefs.getString("basemap", null) } ?: defaults.basemap,
            grid = prefs.getBoolean("grid", defaults.grid),
            precision = prefs.getInt("precision", defaults.precision).takeIf { it in listOf(4, 6, 8, 10) } ?: defaults.precision,
            layers = names?.let { enabled -> Layer.entries.filter { it.name in enabled }.toSet() } ?: defaults.layers,
            parcelLabels = prefs.getBoolean("parcelLabels", defaults.parcelLabels),
            detailedLabels = prefs.getBoolean("detailedLabels", defaults.detailedLabels),
            waypointsVisible = prefs.getBoolean("waypointsVisible", defaults.waypointsVisible),
            cacheOnly = prefs.getBoolean("cacheOnly", defaults.cacheOnly)
        )
    }

    private companion object {
        val OSM_LAYERS = setOf(Layer.LANDMARK, Layer.BUILDING, Layer.ROAD)
    }
}
