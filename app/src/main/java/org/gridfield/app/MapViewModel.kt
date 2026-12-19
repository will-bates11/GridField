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
import org.gridfield.app.data.Mission
import org.gridfield.app.data.MissionItem
import org.gridfield.app.data.MissionPackage
import org.gridfield.app.data.MissionRepository
import org.gridfield.app.data.withId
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
    val missions: List<Mission> = emptyList(),
    val activeMission: String? = null,
    val loading: Boolean = false
)

internal data class MapCamera(val point: Coordinate, val zoom: Double, val rotation: Float)
internal data class Viewport(val areas: List<Area>, val zoom: Double)

internal sealed interface MapEvent {
    data class Message(val text: String) : MapEvent
    data class Imported(val layer: ImportedLayer) : MapEvent
    data class MissionsImported(val missions: List<Mission>, val waypoints: Int) : MapEvent
}

internal class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("gridfield", Context.MODE_PRIVATE)
    private val repo = MapRepository(application)
    private val importRepo = ImportRepository(application)
    private val waypointRepo = WaypointRepository(application)
    private val waypointOperations = Mutex()
    private val missionRepo = MissionRepository(application)
    private val missionOperations = Mutex()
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

    private val initialMissions = viewModelScope.launch {
        val stored = runCatching { missionRepo.list() }.getOrDefault(emptyList())
        val remembered = prefs.getString("activeMission", null)
        mutableState.update {
            it.copy(missions = stored, activeMission = stored.firstOrNull { m -> m.id == remembered }?.id
                ?: stored.lastOrNull()?.id)
        }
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
                // A mission package is restored as missions and waypoints, not kept as an overlay file.
                var missionPackage: MissionPackage? = null
                val imported = importRepo.add(uri) { bytes ->
                    missionPackage = missionRepo.parse(bytes)
                    missionPackage != null
                }
                if (imported == null) {
                    missionPackage?.let { importPackage(it) }
                    return@launch
                }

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

    fun createMission(name: String) = missionOperation { missions ->
        if (missions.size >= MAX_MISSIONS) {
            eventChannel.send(MapEvent.Message("Delete a mission before adding another."))
            return@missionOperation
        }
        val mission = Mission(MissionRepository.newId(), missionName(name, missions))
        missionRepo.save(mission)
        publishMissions(missions + mission, mission.id)
    }

    fun renameMission(id: String, name: String) = changeMission(id) { it.copy(name = missionName(name, emptyList())) }

    fun setMissionVisible(id: String, visible: Boolean) = changeMission(id) { it.copy(visible = visible) }

    /** New symbols and graphics go to the active mission, which is always shown. */
    fun setActiveMission(id: String) = missionOperation { missions ->
        val mission = missions.firstOrNull { it.id == id } ?: return@missionOperation
        val shown = mission.copy(visible = true)
        if (shown != mission) missionRepo.save(shown)
        publishMissions(missions.map { if (it.id == id) shown else it }, id)
    }

    fun deleteMission(id: String) = missionOperation { missions ->
        missionRepo.delete(id)
        val remaining = missions.filterNot { it.id == id }
        val active = state.value.activeMission.takeIf { it != id } ?: remaining.lastOrNull()?.id
        publishMissions(remaining, active)
        eventChannel.send(MapEvent.Message("Mission deleted"))
    }

    /** Replaces the item with the same id wherever it is, or adds it to the active mission. */
    fun saveMissionItem(item: MissionItem) = missionOperation { missions ->
        val owner = missions.firstOrNull { mission -> mission.items.any { it.id == item.id } }
        if (owner != null) {
            val updated = owner.copy(items = owner.items.map { if (it.id == item.id) item else it })
            missionRepo.save(updated)
            publishMissions(missions.map { if (it.id == owner.id) updated else it }, state.value.activeMission)
            return@missionOperation
        }
        val active = missions.firstOrNull { it.id == state.value.activeMission }
            ?: Mission(MissionRepository.newId(), missionName("", missions))
        if (active.items.size >= MAX_MISSION_ITEMS) {
            eventChannel.send(MapEvent.Message("This mission is full. Start a new one."))
            return@missionOperation
        }
        val updated = active.copy(visible = true, items = active.items + item)
        missionRepo.save(updated)
        val merged = if (missions.any { it.id == updated.id }) missions.map { if (it.id == updated.id) updated else it }
            else missions + updated
        publishMissions(merged, updated.id)
    }

    fun deleteMissionItem(id: String) = missionOperation { missions ->
        val owner = missions.firstOrNull { mission -> mission.items.any { it.id == id } } ?: return@missionOperation
        val updated = owner.copy(items = owner.items.filterNot { it.id == id })
        missionRepo.save(updated)
        publishMissions(missions.map { if (it.id == owner.id) updated else it }, state.value.activeMission)
    }

    /** Exports the chosen missions, or all of them, together with every waypoint. */
    fun exportMissions(uri: Uri, ids: Set<String>?, kmz: Boolean) = missionOperation { missions ->
        val chosen = missions.filter { ids == null || it.id in ids }
        val waypoints = waypointOperations.withLock { waypointRepo.list() }
        missionRepo.export(uri, chosen, waypoints, kmz)
        val items = chosen.sumOf { it.items.size }
        eventChannel.send(MapEvent.Message(
            "Exported ${chosen.size} missions, $items items, and ${waypoints.size} waypoints"))
    }

    private suspend fun importPackage(contents: MissionPackage) {
        initialMissions.join()
        val added = missionOperations.withLock {
            val existing = state.value.missions
            // Imported missions get fresh ids, so loading a package twice never overwrites local edits.
            val copies = contents.missions.filter { it.items.isNotEmpty() }
                .take((MAX_MISSIONS - existing.size).coerceAtLeast(0))
                .map { mission ->
                    mission.copy(id = MissionRepository.newId(), visible = true,
                        items = mission.items.take(MAX_MISSION_ITEMS).map { it.withId(MissionRepository.newId()) })
                }
            copies.forEach { missionRepo.save(it) }
            publishMissions(existing + copies, copies.lastOrNull()?.id ?: state.value.activeMission)
            copies
        }
        val restored = if (contents.waypoints.isEmpty()) 0 else waypointOperations.withLock {
            waypointRepo.restore(contents.waypoints).also { reloadWaypoints() }
        }
        if (restored > 0) updateSettings { it.copy(waypointsVisible = true) }
        if (added.isEmpty() && restored == 0) {
            eventChannel.send(MapEvent.Message("Nothing new to import from this mission package."))
        } else eventChannel.send(MapEvent.MissionsImported(added, restored))
    }

    private fun changeMission(id: String, change: (Mission) -> Mission) = missionOperation { missions ->
        val mission = missions.firstOrNull { it.id == id } ?: return@missionOperation
        val updated = change(mission)
        if (updated == mission) return@missionOperation
        missionRepo.save(updated)
        publishMissions(missions.map { if (it.id == id) updated else it }, state.value.activeMission)
    }

    private fun publishMissions(missions: List<Mission>, active: String?) {
        prefs.edit().putString("activeMission", active).apply()
        mutableState.update { it.copy(missions = missions, activeMission = active) }
    }

    private fun missionName(requested: String, existing: List<Mission>): String =
        requested.trim().take(60).ifBlank {
            generateSequence(existing.size + 1) { it + 1 }.map { "Mission $it" }
                .first { name -> existing.none { it.name == name } }
        }

    private fun missionOperation(operation: suspend (List<Mission>) -> Unit) {
        viewModelScope.launch {
            initialMissions.join()
            try {
                missionOperations.withLock { operation(state.value.missions) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                eventChannel.send(MapEvent.Message("Mission change failed. Please try again."))
            }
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
        const val MAX_MISSIONS = 100
        const val MAX_MISSION_ITEMS = 2000
    }
}
