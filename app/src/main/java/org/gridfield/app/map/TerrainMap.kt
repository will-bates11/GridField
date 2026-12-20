package org.gridfield.app.map

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gridfield.app.MapCamera
import org.gridfield.app.data.Area
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.Feature
import org.gridfield.app.data.Mission
import org.gridfield.app.data.Shape
import org.gridfield.app.data.Waypoint
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

internal data class TerrainCamera(
    val map: MapCamera,
    val pitch: Double,
    val areas: List<Area>
)

internal data class TerrainSettings(
    val base: BaseMap,
    val grid: Boolean,
    val offline: Boolean,
    val sample: Boolean
) {
    fun json() = JSONObject()
        .put("base", base.name.lowercase(Locale.ROOT))
        .put("grid", grid)
        .put("offline", offline)
        .put("sample", sample)
}

internal class TerrainMap(
    context: Context,
    private val onCamera: (TerrainCamera, Boolean) -> Unit,
    private val onReady: () -> Unit,
    private val onUnavailable: () -> Unit,
    private val onTouch: () -> Unit,
    private val onLongPress: (Coordinate) -> Unit,
    private val onFeature: (Feature) -> Unit,
    private val onWaypoint: (Waypoint) -> Unit
) {
    val view = WebView(context)
    private val handler = Handler(Looper.getMainLooper())
    private val requests = TerrainTiles(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sceneBuild: Job? = null
    private var requestedPage = false
    private var initialized = false
    private var ready = false
    private var open = false
    private var released = false
    private var camera = MapCamera(Coordinate(0.0, 0.0), 3.0, 0f)
    private var pitch = 56.0
    private var sampleRequested = false
    private var settings = TerrainSettings(BaseMap.STREET, true, false, false)
    private var features: List<Feature> = emptyList()
    private var featureKeys = emptyMap<String, Feature>()
    private var featureData: JSONObject? = null
    private var missions: List<Mission> = emptyList()
    private var missionBuild: Job? = null
    private var missionData: JSONObject? = null
    private var change = 0
    private var markers = emptyList<Waypoint>()
    private var fix: Coordinate? = null
    private var anchor: Coordinate? = null
    private val loadTimeout = Runnable { if (open && !ready) onUnavailable() }

    init {
        configureWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        view.setBackgroundColor(0xFF192C26.toInt())
        view.contentDescription = "Interactive 3D terrain map"
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        view.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            builtInZoomControls = false
            setSupportZoom(false)
        }
        view.addJavascriptInterface(Bridge(), "GridFieldBridge")
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                request.url.toString() != TerrainTiles.START

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                requests.intercept(request)

            override fun onPageFinished(view: WebView, url: String) {
                if (initialized || released || url != TerrainTiles.START) return
                initialized = true
                evaluate("start", JSONObject().put("camera", camera.json(pitch)).put("config", settings.json()).toString())
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                handler.post { if (!released) onUnavailable() }
                return true
            }
        }
    }

    fun show(camera: MapCamera, pitch: Double) {
        this.camera = camera
        this.pitch = pitch
        open = true
        view.onResume()
        if (ready) evaluate("show", camera.json(pitch).toString())
        else {
            if (!requestedPage) {
                requestedPage = true
                view.loadUrl(TerrainTiles.START)
            }
            handler.removeCallbacks(loadTimeout)
            handler.postDelayed(loadTimeout, 40_000)
        }
    }

    fun hide() {
        open = false
        handler.removeCallbacks(loadTimeout)
        view.onPause()
    }

    fun pause() = view.onPause()

    fun resume() {
        if (open) view.onResume()
    }

    fun destroy() {
        released = true
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        view.removeJavascriptInterface("GridFieldBridge")
        view.stopLoading()
        view.destroy()
    }

    fun configure(settings: TerrainSettings) {
        requests.offline = settings.offline
        if (this.settings == settings) return
        this.settings = settings
        if (ready) evaluate("configure", settings.json().toString())
    }

    fun move(point: Coordinate, zoom: Double, bearing: Float? = null, pitched: Double? = null) {
        camera = camera.copy(point = point, zoom = zoom, rotation = bearing ?: camera.rotation)
        if (pitched != null) pitch = pitched
        if (ready) {
            val args = camera.json(pitch)
            if (bearing == null) args.remove("bearing")
            if (pitched == null) args.remove("pitch")
            evaluate("move", args.toString())
        }
    }

    fun zoom(delta: Int) {
        if (ready) evaluate("zoomBy", delta.toString())
    }

    fun north() {
        if (ready) evaluate("north")
    }

    fun tilt(value: Double) {
        pitch = value
        if (ready) evaluate("tilt", value.toString())
    }

    fun sample(enabled: Boolean) {
        sampleRequested = enabled
        if (ready) evaluate("sample", enabled.toString())
    }

    fun showFeatures(items: List<Feature>) {
        if (features === items) return
        features = items
        sceneBuild?.cancel()
        val revision = ++change
        sceneBuild = scope.launch {
            val entries = withContext(Dispatchers.Default) {
                val json = JSONArray()
                val lookup = LinkedHashMap<String, Feature>()
                for ((index, feature) in items.withIndex()) {
                    val key = "$revision.$index"
                    lookup[key] = feature
                    val properties = JSONObject().put("key", key).put("layer", feature.layer.name)
                    feature.shapes.forEach { shape ->
                        val geometry = when (shape) {
                            is Shape.Pin -> geometry("Point", shape.point.xy())
                            is Shape.Line -> geometry("LineString", points(shape.points))
                            is Shape.Polygon -> {
                                val rings = JSONArray()
                                shape.rings.forEach { ring ->
                                    rings.put(points(ring).apply {
                                        if (ring.isNotEmpty() && ring.first() != ring.last()) put(ring.first().xy())
                                    })
                                }
                                geometry("Polygon", rings)
                            }
                        }
                        json.put(JSONObject().put("type", "Feature").put("geometry", geometry)
                            .put("properties", properties))
                    }
                }
                JSONObject().put("type", "FeatureCollection").put("features", json) to lookup
            }
            featureData = entries.first
            featureKeys = entries.second
            if (ready) pushFeatures()
        }
    }

    /** Mission diagrams are shown in this view but edited on the flat map. */
    fun showMissions(items: List<Mission>) {
        if (missions === items) return
        missions = items
        missionBuild?.cancel()
        missionBuild = scope.launch {
            missionData = withContext(Dispatchers.Default) { MissionScene.build(items) }
            if (ready) pushMissions()
        }
    }

    fun showMarkers(waypoints: List<Waypoint>, fix: Coordinate?, anchor: Coordinate?) {
        if (markers === waypoints && this.fix == fix && this.anchor == anchor) return
        markers = waypoints
        this.fix = fix
        this.anchor = anchor
        if (ready) pushMarkers()
    }

    private fun pushFeatures() {
        featureData?.let { evaluate("update", JSONObject().put("features", it).toString()) }
    }

    private fun pushMissions() {
        missionData?.let { evaluate("update", JSONObject().put("missions", it).toString()) }
    }

    private fun pushMarkers() {
        val points = JSONArray()
        for (waypoint in markers) points.put(waypoint.point.objectValue()
            .put("key", waypoint.id).put("label", waypoint.title).put("symbol", waypoint.symbol.name))
        evaluate("update", JSONObject().put("waypoints", points)
            .put("fix", fix?.objectValue() ?: JSONObject.NULL)
            .put("anchor", anchor?.objectValue() ?: JSONObject.NULL).toString())
    }

    private fun evaluate(method: String, args: String = "") {
        if (!released) view.evaluateJavascript("window.GridMap?.$method($args)", null)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun ready() {
            handler.post {
                if (released) return@post
                ready = true
                handler.removeCallbacks(loadTimeout)
                evaluate("configure", settings.json().toString())
                if (sampleRequested) evaluate("sample", "true") else evaluate("show", camera.json(pitch).toString())
                pushFeatures()
                pushMissions()
                pushMarkers()

                if (open) onReady()
            }
        }

        @JavascriptInterface
        fun failed() {
            handler.post { if (!released) onUnavailable() }
        }

        @JavascriptInterface
        fun userTouch() {
            handler.post { if (open && !released) onTouch() }
        }

        @JavascriptInterface
        fun camera(payload: String) {
            if (payload.length > 2000) return
            val update = runCatching {
                val obj = JSONObject(payload)
                val xy = obj.getJSONArray("center")
                val point = Coordinate(xy.getDouble(1).coerceIn(-90.0, 90.0), normalize(xy.getDouble(0)))
                val camera = MapCamera(point, (obj.getDouble("zoom") + 1).coerceIn(2.0, 22.0),
                    (-obj.getDouble("bearing")).toFloat())
                TerrainCamera(camera, obj.getDouble("pitch").coerceIn(0.0, 72.0), areas(obj)) to obj.optBoolean("settled")
            }.getOrNull() ?: return
            handler.post {
                if (open && !released) {
                    camera = update.first.map
                    pitch = update.first.pitch
                    onCamera(update.first, update.second)
                }
            }
        }

        @JavascriptInterface
        fun tapFeature(key: String) {
            handler.post { if (open && !released) featureKeys[key]?.let(onFeature) }
        }

        @JavascriptInterface
        fun tapWaypoint(id: String) {
            handler.post { if (open && !released) markers.firstOrNull { it.id == id }?.let(onWaypoint) }
        }

        @JavascriptInterface
        fun longPress(latitude: Double, longitude: Double) {
            if (latitude !in -90.0..90.0 || !longitude.isFinite()) return
            val point = Coordinate(latitude, normalize(longitude))
            handler.post { if (open && !released) onLongPress(point) }
        }
    }

    private fun areas(obj: JSONObject): List<Area> {
        val south = obj.getDouble("south").coerceIn(-90.0, 90.0)
        val north = obj.getDouble("north").coerceIn(-90.0, 90.0)
        val first = obj.getDouble("west")
        val last = obj.getDouble("east")
        if (last - first >= 360.0) return listOf(Area(-180.0, south, 180.0, north))
        val west = normalize(first)
        val east = normalize(last)
        if (east >= west) return listOf(Area(west, south, east, north))
        return listOf(Area(west, south, 180.0, north), Area(-180.0, south, east, north))
    }

    private fun normalize(lon: Double) = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
    private fun geometry(type: String, coordinates: JSONArray) =
        JSONObject().put("type", type).put("coordinates", coordinates)

    private fun points(points: List<Coordinate>) = JSONArray().apply { points.forEach { put(it.xy()) } }
    private fun Coordinate.xy() = JSONArray().put(lon).put(lat)
    private fun Coordinate.objectValue() = JSONObject().put("latitude", lat).put("longitude", lon)
    private fun MapCamera.json(pitch: Double) = JSONObject().put("center", point.xy())
        .put("zoom", zoom - 1.0).put("bearing", -rotation.toDouble()).put("pitch", pitch)
}
