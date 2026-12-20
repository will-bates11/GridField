package org.gridfield.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.gridfield.app.data.Area
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.Feature
import org.gridfield.app.data.ImportedLayer
import org.gridfield.app.data.Layer
import org.gridfield.app.data.MissionGraphic
import org.gridfield.app.data.MissionSymbol
import org.gridfield.app.data.Shape
import org.gridfield.app.data.USER_AGENT
import org.gridfield.app.data.Waypoint
import org.gridfield.app.data.WaypointSymbol
import org.gridfield.app.map.BaseMap
import org.gridfield.app.map.FeatureOverlays
import org.gridfield.app.map.FixOverlay
import org.gridfield.app.map.ImageryTileProvider
import org.gridfield.app.map.LocationFix
import org.gridfield.app.map.MgrsCoordinates
import org.gridfield.app.map.STREET_DETAIL_ZOOM
import org.gridfield.app.map.StreetDetailOverlay
import org.gridfield.app.map.TerrainCamera
import org.gridfield.app.map.TerrainControls
import org.gridfield.app.map.TerrainMap
import org.gridfield.app.map.TerrainSettings
import org.gridfield.app.map.WaypointIcon
import org.gridfield.app.map.WaypointOverlay
import org.gridfield.app.map.createMgrsOverlay
import org.gridfield.app.map.geo
import org.gridfield.app.map.gridSpacing
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.TilesOverlay
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val model: MapViewModel by viewModels()
    private val handler = Handler(Looper.getMainLooper())
    private val density get() = resources.displayMetrics.density

    private lateinit var root: LinearLayout
    private lateinit var map: MapView
    private lateinit var mapFrame: FrameLayout
    private lateinit var terrainControls: TerrainControls
    private lateinit var grid: TilesOverlay
    private lateinit var streets: StreetDetailOverlay
    private var gridStyle = 0
    private lateinit var annotations: FeatureOverlays
    private lateinit var fixOverlay: FixOverlay
    private lateinit var waypointOverlay: WaypointOverlay
    private lateinit var missionTools: MissionTools
    private var missionExport: Set<String>? = null
    private lateinit var search: EditText
    private lateinit var searchError: TextView
    private lateinit var centerText: TextView
    private lateinit var gpsText: TextView
    private lateinit var gpsDetail: TextView
    private lateinit var status: TextView
    private lateinit var networkBadge: TextView
    private lateinit var mapCredit: TextView
    private lateinit var mapMessage: TextView
    private lateinit var scaleText: TextView
    private lateinit var compass: Button
    private lateinit var locateButton: Button

    private var renderedSettings: MapSettings? = null
    private var terrain: TerrainMap? = null
    private var terrainActive = false
    private var terrainReady = false
    private var terrainCamera: TerrainCamera? = null
    private var beforeSample: TerrainCamera? = null
    private var terrainPitch = 56.0
    private var visibleFeatures: List<Feature> = emptyList()
    private var mapMissing = false
    private var lastMapMessage = ""
    private var location: Location? = null
    private var following = false
    private var receiving = false
    private var networkRegistered = false
    private var downX = 0f
    private var downY = 0f
    private var previousTouchAngle: Double? = null

    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }

    // The contracts are registered by ComponentActivity and require no Fragment dependency.
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocationPermission()) requestLocate()
        else toast("Location permission is needed for the GPS readout.")
    }
    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::import)
    }

    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri ->
        uri?.let(model::exportWaypoints)
    }

    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val missionGeoJsonPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/geo+json")) { uri ->
        uri?.let { model.exportMissions(it, missionExport, kmz = false) }
    }

    @SuppressLint("InvalidFragmentVersionForActivityResult")
    private val missionKmzPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.google-earth.kmz")) { uri ->
        uri?.let { model.exportMissions(it, missionExport, kmz = true) }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = postNetworkCheck()
        override fun onLost(network: Network) = postNetworkCheck()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = postNetworkCheck()
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(newLocation: Location) = acceptLocation(newLocation)
        override fun onProviderEnabled(provider: String) = startLocation()
        override fun onProviderDisabled(provider: String) {
            if (!anyLocationProviderOn()) clearFix()
            updateGpsReadout()
        }
    }

    private val settled = Runnable {
        publishViewport()
        checkMapTiles()
    }

    private val streetSettled = Runnable { updateStreetDetail() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val configuration = Configuration.getInstance()
        val directory = File(filesDir, "osmdroid")
        configuration.osmdroidBasePath = directory
        configuration.osmdroidTileCache = File(directory, "tiles").apply { mkdirs() }
        configuration.userAgentValue = USER_AGENT
        configuration.tileFileSystemCacheMaxBytes = 220L * 1024 * 1024
        configuration.tileFileSystemCacheTrimBytes = 180L * 1024 * 1024
        configuration.isMapTileDownloaderFollowRedirects = true

        val current = model.state.value.settings
        map = MapView(this, ImageryTileProvider(applicationContext, current.basemap.source)).apply {

            setTilesScaledToDpi(true)
            setMinZoomLevel(2.0)
            setMaxZoomLevel(22.0)
            setVerticalMapRepetitionEnabled(false)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            overlayManager.tilesOverlay.loadingBackgroundColor = 0xFF24352B.toInt()
            overlayManager.tilesOverlay.loadingLineColor = 0xFF24352B.toInt()
        }
        streets = StreetDetailOverlay(this) {
            updateGridStyle()
            updateMapMessage()
            map.invalidate()
        }
        grid = createMgrsOverlay(map)
        grid.isEnabled = current.grid
        annotations = FeatureOverlays(map, ::showFeature)
        fixOverlay = FixOverlay(density)
        waypointOverlay = WaypointOverlay(map, ::showWaypoint)
        val mapPress = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(point: GeoPoint) = false
            override fun longPressHelper(point: GeoPoint): Boolean {
                setFollowing(false)
                missionTools.showAddMenu(point.toCoordinate()) { editWaypoint(it) }
                return true
            }
        })
        map.overlays.addAll(listOf(streets, mapPress, annotations.geometry, grid, annotations.labels, fixOverlay,
            waypointOverlay.markers, waypointOverlay.labels))

        buildScreen()
        missionTools = MissionTools(this, map, mapFrame, model,
            export = { ids, kmz, name ->
                missionExport = ids
                val file = name.filter { it.isLetterOrDigit() || it in " -_" }.trim().ifEmpty { "GridField-mission" }
                if (kmz) missionKmzPicker.launch("$file.kmz") else missionGeoJsonPicker.launch("$file.geojson")
            },
            importFile = { filePicker.launch(arrayOf("*/*")) },
            goTo = ::zoomTo)
        // The diagram sits above every other layer so its handles get touches first.
        map.overlays.add(missionTools.overlay)
        val camera = model.initialCamera()
        map.controller.setZoom(camera.zoom)
        map.controller.setCenter(camera.point.geo())
        map.setMapOrientation(camera.rotation)
        map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean { moved(); return false }
            override fun onZoom(event: ZoomEvent?): Boolean { moved(); return false }
        })
        map.addOnFirstLayoutListener { _, _, _, _, _ -> moved() }
        map.doOnPreDraw { updateStreetDetail() }
        map.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) moved()
        }
        map.setOnTouchListener { _, event ->
            rotateFrom(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = event.x; downY = event.y }
                MotionEvent.ACTION_MOVE -> if (following &&
                    (event.pointerCount > 1 || hypot(event.x - downX, event.y - downY) > px(13))
                ) setFollowing(false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> moved()
            }
            false
        }
        map.overlayManager.tilesOverlay.tileStates.runAfters.add {
            val tiles = map.overlayManager.tilesOverlay.tileStates
            if (tiles.notFound != tiles.total && mapMissing) {
                mapMissing = false
                map.post(::updateMapMessage)
            }
        }

        render(model.state.value)
        if (savedInstanceState?.getBoolean("terrain_mode") == true) {
            map.post {
                terrainPitch = savedInstanceState.getDouble("terrain_pitch", 56.0)
                setTerrainMode(true)
                if (savedInstanceState.getBoolean("terrain_sample")) toggleTerrainSample()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.state.collect(::render) }
                launch {
                    model.events.collect { event ->
                        when (event) {
                            is MapEvent.Message -> toast(event.text, long = true)
                            is MapEvent.Imported -> {
                                showImported(event.layer)
                                toast("Imported ${event.layer.name}")
                            }
                            is MapEvent.MissionsImported -> {
                                val items = event.missions.sumOf { it.items.size }
                                toast("Imported ${event.missions.size} missions, $items items, and " +
                                    "${event.waypoints} new waypoints", long = true)
                                zoomTo(event.missions.flatMap { it.items }.flatMap { item ->
                                    when (item) {
                                        is MissionSymbol -> listOf(item.point)
                                        is MissionGraphic -> item.points
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (terrainActive) terrain?.resume() else map.onResume()
        updateNetwork()
        if (!networkRegistered) {
            connectivity.registerDefaultNetworkCallback(networkCallback)
            networkRegistered = true
        }
        startLocation()
        moved()
    }

    override fun onPause() {
        handler.removeCallbacks(settled)
        handler.removeCallbacks(streetSettled)
        saveCamera()
        if (networkRegistered) {
            connectivity.unregisterNetworkCallback(networkCallback)
            networkRegistered = false
        }
        locationManager.removeUpdates(locationListener)
        receiving = false
        if (terrainActive) terrain?.pause() else map.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("terrain_mode", terrainActive)
        outState.putBoolean("terrain_sample", beforeSample != null)
        outState.putDouble("terrain_pitch", terrainPitch)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removeTerrain()
        super.onDestroy()
    }

    private fun buildScreen() {
        root = column().apply {
            setBackgroundColor(BACKGROUND)
            isFocusableInTouchMode = true
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val padding = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        val header = column().apply { setPadding(px(15), px(5), px(15), px(9)) }
        root.addView(header, LinearLayout.LayoutParams(-1, -2))

        val titleBar = row()
        header.addView(titleBar, LinearLayout.LayoutParams(-1, px(54)))
        titleBar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_gridfield) },
            LinearLayout.LayoutParams(px(32), px(32)))
        titleBar.addView(txt("GridField", 22, PRIMARY, bold = true).apply {
            setPadding(px(7), 0, 0, 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, -2, 1f))
        titleBar.addView(button("Points", "Saved waypoints", filled = false, ::showWaypoints),
            LinearLayout.LayoutParams(px(72), px(46)))
        titleBar.addView(button("Layers", "Map layers and settings", filled = false, ::showSettings),
            LinearLayout.LayoutParams(px(75), px(46)).apply { marginStart = px(6) })

        val form = row()
        header.addView(form, LinearLayout.LayoutParams(-1, px(50)))
        search = EditText(this).apply {
            id = R.id.mgrs_search
            hint = "Go to MGRS"
            contentDescription = "MGRS coordinate"
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            imeOptions = EditorInfo.IME_ACTION_GO
            setTextSize(15f)
            typeface = Typeface.MONOSPACE
            setTextColor(PRIMARY)
            setHintTextColor(MUTED)
            setPadding(px(13), 0, px(9), 0)
            background = panel(PANEL, 10, BORDER)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO) { goToSearch(); true } else false
            }
        }
        form.addView(search, LinearLayout.LayoutParams(0, -1, 1f))
        form.addView(button("Go", "Go to coordinate", filled = true, ::goToSearch),
            LinearLayout.LayoutParams(px(63), -1).apply { marginStart = px(8) })
        searchError = txt("", 12, 0xFFFFBAA9.toInt()).apply {
            visibility = View.GONE
            setPadding(px(2), px(5), 0, 0)
        }
        header.addView(searchError)

        val frame = FrameLayout(this).also { mapFrame = it }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        frame.addView(map, FrameLayout.LayoutParams(-1, -1))
        drawCrosshair(frame)

        val topStart = column()
        frame.addView(topStart, overlayParams(-2, -2, Gravity.TOP or Gravity.START, 12))
        terrainControls = TerrainControls(this, frame, topStart, ::setTerrainMode,
            { value -> terrainPitch = value; terrain?.tilt(value) }, ::toggleTerrainSample)
        scaleText = txt("", 12, PRIMARY, bold = true).apply {
            setPadding(px(9), px(6), px(9), px(6))
            background = panel(0xDE162119.toInt(), 7, 0x96546457.toInt())
            minimumHeight = px(34)
            isFocusable = true
            setOnClickListener { model.updateSettings { it.copy(grid = !it.grid) } }
        }
        topStart.addView(scaleText)
        mapMessage = txt("", 12, PRIMARY).apply {
            setPadding(px(9), px(6), px(9), px(6))
            background = panel(0xE0162119.toInt(), 7, BORDER)
            visibility = View.GONE
        }
        topStart.addView(mapMessage, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6) })

        compass = button("N", "Reset map to north up", false) {
            if (terrainActive) terrain?.north() else {
                map.setMapOrientation(0f)
                moved()
            }
        }
        frame.addView(compass, overlayParams(px(49), px(49), Gravity.TOP or Gravity.END, 12))

        val controls = column()
        frame.addView(controls, overlayParams(px(54), -2, Gravity.END or Gravity.BOTTOM, 12).apply {
            bottomMargin = px(41)
        })
        controls.addView(button("+", "Zoom in", false) {
            if (terrainActive) terrain?.zoom(1) else map.controller.zoomIn()
        }.apply { textSize = 23f },
            LinearLayout.LayoutParams(-1, px(49)))
        controls.addView(button("−", "Zoom out", false) {
            if (terrainActive) terrain?.zoom(-1) else map.controller.zoomOut()
        }.apply { textSize = 23f },
            LinearLayout.LayoutParams(-1, px(49)).apply { topMargin = px(5) })
        locateButton = button("◎", "Find and follow my location", false, ::requestLocate).apply { textSize = 24f }
        controls.addView(locateButton, LinearLayout.LayoutParams(-1, px(54)).apply { topMargin = px(9) })

        mapCredit = txt("", 10, PRIMARY).apply {
            setPadding(px(7), px(3), px(7), px(3))
            maxLines = 2
            background = panel(0xD9162119.toInt(), 4)
        }
        frame.addView(mapCredit, overlayParams(-1, -2, Gravity.BOTTOM, 5).apply {
            marginEnd = px(6)
            marginStart = px(6)
        })

        val footer = column().apply { setPadding(px(15), px(8), px(15), px(9)) }
        val centerRow = row()
        footer.addView(centerRow, LinearLayout.LayoutParams(-1, px(30)))
        centerRow.addView(txt("CENTER", 10, MUTED, bold = true),
            LinearLayout.LayoutParams(px(56), -2))
        centerText = txt("–", 15, PRIMARY, mono = true).apply {
            setSingleLine()
            setOnClickListener { copyMgrs(this.text.toString()) }
            contentDescription = "Map center MGRS. Tap to copy."
        }
        centerRow.addView(centerText, LinearLayout.LayoutParams(0, -1, 1f))
        networkBadge = txt("", 10, ACCENT, bold = true).apply {
            setPadding(px(7), px(4), px(7), px(4))
            background = panel(0xFF233629.toInt(), 4)
        }
        centerRow.addView(networkBadge)
        val gpsRow = row().apply {
            setOnClickListener {
                if (location != null) copyMgrs(gpsText.text.toString()) else requestLocate()
            }
        }
        footer.addView(gpsRow, LinearLayout.LayoutParams(-1, px(39)))
        gpsRow.addView(txt("GPS", 10, MUTED, bold = true), LinearLayout.LayoutParams(px(56), -2))
        gpsText = txt("", 15, ACCENT, bold = true, mono = true)
        gpsRow.addView(gpsText, LinearLayout.LayoutParams(0, -2, 1f))
        gpsDetail = txt("", 11, MUTED).apply { gravity = Gravity.END }
        gpsRow.addView(gpsDetail, LinearLayout.LayoutParams(-2, -2))
        status = txt("", 11, PRIMARY).apply {
            setPadding(px(9), px(5), px(9), px(5))
            maxWidth = px(240)
            maxLines = 3
            background = panel(0xE0162119.toInt(), 7, BORDER)
            visibility = View.GONE
            setOnClickListener { toast(text.toString(), long = true) }
        }
        topStart.addView(status, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6) })
        root.addView(footer, LinearLayout.LayoutParams(-1, -2))
        root.requestFocus()
    }

    private fun drawCrosshair(frame: FrameLayout) {
        val cross = object : View(this) {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: android.graphics.Canvas) {
                val x = width / 2f
                val y = height / 2f
                val inner = 4f * density
                val outer = 12f * density
                fun drawLines() {
                    canvas.drawLine(x - outer, y, x - inner, y, paint)
                    canvas.drawLine(x + inner, y, x + outer, y, paint)
                    canvas.drawLine(x, y - outer, x, y - inner, paint)
                    canvas.drawLine(x, y + inner, x, y + outer, paint)
                }
                paint.strokeWidth = 3.5f * density
                paint.color = 0xB219251D.toInt()
                drawLines()
                paint.strokeWidth = 1.35f * density
                paint.color = ACCENT
                drawLines()
            }
        }
        cross.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        frame.addView(cross, FrameLayout.LayoutParams(px(32), px(32), Gravity.CENTER))
    }

    private fun render(state: MapState) {
        val settings = state.settings
        val previous = renderedSettings
        renderedSettings = settings
        if (previous?.basemap != settings.basemap) {
            if (map.tileProvider.tileSource !== settings.basemap.source) map.setTileSource(settings.basemap.source)
            mapMissing = false
            handler.removeCallbacks(settled)
            handler.postDelayed(settled, 1200)
        }
        grid.isEnabled = settings.grid
        waypointOverlay.render(state.waypoints, settings.waypointsVisible)
        missionTools.render(state)
        val offline = settings.cacheOnly || !state.online
        if (map.useDataConnection() == offline) {
            map.setUseDataConnection(!offline)
            map.invalidate()
        }
        networkBadge.text = when {
            offline -> "OFFLINE"
            state.networkValidated -> "ONLINE"
            else -> "LIMITED"
        }
        updateMapCredit(state)
        val features = buildList {
            if (Layer.PARCEL in settings.layers) addAll(state.parcel.features)
            addAll(state.osm.features.filter { it.layer in settings.layers })
            if (Layer.IMPORT in settings.layers) state.imports.forEach { addAll(it.features) }
        }
        if (features != visibleFeatures || previous?.parcelLabels != settings.parcelLabels ||
            previous.detailedLabels != settings.detailedLabels
        ) {
            annotations.draw(features, settings.parcelLabels, settings.detailedLabels)
            visibleFeatures = features
        }
        if (terrainActive) refreshTerrain(state)
        else updateStreetDetail()
        val notes = (listOfNotNull("Loading map layers…".takeIf { state.loading }) +
            state.parcel.notes.takeIf { Layer.PARCEL in settings.layers }.orEmpty() + state.osm.notes)
            .distinct().joinToString("  ·  ")
        if (status.text.toString() != notes) status.text = notes
        status.visibility = if (notes.isBlank()) View.GONE else View.VISIBLE
        updateCoordinateReadouts()
        updateMapMessage()
        map.invalidate()
    }

    private fun setTerrainMode(enabled: Boolean) {
        if (terrainActive == enabled) return
        val camera = beforeSample?.map ?: currentCamera()
        terrainActive = enabled
        if (enabled) {
            setFollowing(false)
            val settings = model.state.value.settings
            streets.update(emptyList(), 0.0, settings.basemap, settings.cacheOnly || !model.state.value.online)
            terrainCamera = TerrainCamera(camera, terrainPitch, emptyList())
            val renderer = terrain ?: createTerrain().also { terrain = it }
            renderer.view.visibility = View.VISIBLE
            map.visibility = View.INVISIBLE
            map.onPause()
            refreshTerrain(model.state.value)
            renderer.show(camera, terrainPitch)
        } else {
            if (beforeSample != null) terrain?.sample(false)
            beforeSample = null
            terrain?.hide()
            terrain?.view?.visibility = View.GONE
            terrainCamera = null
            map.visibility = View.VISIBLE
            map.onResume()
            map.setMapOrientation(camera.rotation)
            map.controller.setZoom(camera.zoom)
            map.controller.setCenter(camera.point.geo())
        }
        terrainControls.select(enabled, beforeSample != null)
        terrainControls.setPitch(terrainPitch)
        missionTools.setAvailable(!enabled)
        updateMapCredit(model.state.value)
        updateMapMessage()
        moved()
    }

    private fun createTerrain(): TerrainMap = TerrainMap(
        this,
        onCamera = { camera, settled ->
            if (terrainActive) {
                terrainCamera = camera
                terrainPitch = camera.pitch
                terrainControls.setPitch(terrainPitch)
                if (settled) moved() else updateCoordinateReadouts()
            }
        },
        onReady = {
            terrainReady = true
            updateMapMessage()
        },
        onUnavailable = {
            if (terrainActive) {
                setTerrainMode(false)
                toast("3D terrain needs WebGL support in Android System WebView.")
            }
            terrainReady = false
            removeTerrain()
        },
        onTouch = { if (following) setFollowing(false) },
        onLongPress = {
            setFollowing(false)
            editWaypoint(it)
        },
        onFeature = ::showFeature,
        onWaypoint = ::showWaypoint
    ).also {
        terrainReady = false
        mapFrame.addView(it.view, 1, FrameLayout.LayoutParams(-1, -1))
    }

    private fun removeTerrain() {
        terrain?.let {
            mapFrame.removeView(it.view)
            it.destroy()
        }
        terrain = null
    }

    private fun refreshTerrain(state: MapState) {
        terrain?.apply {
            configure(TerrainSettings(state.settings.basemap, state.settings.grid,
                state.settings.cacheOnly || !state.online, beforeSample != null))
            showFeatures(visibleFeatures)
            showMissions(state.missions)
            showMarkers(
if (state.settings.waypointsVisible) state.waypoints else emptyList(),
                fixOverlay.location?.point, fixOverlay.destination)
        }
    }

    private fun toggleTerrainSample() {
        val renderer = terrain ?: return
        val previous = beforeSample
        if (previous == null) {
            setFollowing(false)
            val start = terrainCamera ?: TerrainCamera(currentCamera(), terrainPitch, emptyList())
            model.saveCamera(start.map)
            beforeSample = start
            refreshTerrain(model.state.value)
            renderer.sample(true)
        } else {
            beforeSample = null
            renderer.sample(false)
            refreshTerrain(model.state.value)
            renderer.move(previous.map.point, previous.map.zoom, previous.map.rotation, previous.pitch)
        }
        terrainControls.select(terrainActive, beforeSample != null)
        updateMapCredit(model.state.value)
        updateMapMessage()
    }

    private fun updateMapCredit(state: MapState) {
        val settings = state.settings
        val credit = when {
            beforeSample != null -> "USDA & USGS imagery · Mapzen elevation"
            terrainActive -> settings.basemap.credit + " · Mapzen elevation"
            else -> settings.basemap.credit
        }
        mapCredit.text = credit + if ((beforeSample != null || settings.basemap != BaseMap.STREET) &&
            (state.osm.features.any { it.layer in settings.layers } ||
                beforeSample == null && map.width > 0 && currentCamera().zoom >= STREET_DETAIL_ZOOM)
        ) " · © OpenStreetMap contributors" else ""
    }

    private fun moveMap(point: Coordinate, zoom: Double) {
        if (terrainActive) {
            if (beforeSample != null) {
                beforeSample = null
                terrain?.sample(false)
                refreshTerrain(model.state.value)
                terrainControls.select(true, false)
                updateMapCredit(model.state.value)
                updateMapMessage()
            }
            terrain?.move(point, zoom)
        } else {
            map.controller.setZoom(zoom)
            map.controller.setCenter(point.geo())
        }
        moved()
    }

    private fun rotateFrom(event: MotionEvent) {
        if (event.pointerCount != 2 || event.actionMasked == MotionEvent.ACTION_POINTER_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            previousTouchAngle = null
            return
        }
        val angle = Math.toDegrees(kotlin.math.atan2(
            (event.getY(1) - event.getY(0)).toDouble(), (event.getX(1) - event.getX(0)).toDouble()
        ))
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            previousTouchAngle?.let { before ->
                val delta = normalizeLon(angle - before)
                if (abs(delta) > 0.08) map.setMapOrientation(map.mapOrientation + delta.toFloat())
            }
        }
        previousTouchAngle = angle
    }

    private fun moved() {
        if (!::centerText.isInitialized) return
        updateCoordinateReadouts()
        handler.removeCallbacks(settled)
        handler.postDelayed(settled, 650)
        handler.removeCallbacks(streetSettled)
        if (!terrainActive) handler.postDelayed(streetSettled, 170)
    }

    private fun updateCoordinateReadouts() {
        val settings = model.state.value.settings
        val camera = if (map.width > 0) currentCamera() else model.initialCamera()
        if (map.width > 0) {
            val text = MgrsCoordinates.at(camera.point, settings.precision) ?: "Outside UTM coverage"
            if (centerText.text.toString() != text) centerText.text = text
        }
        val scale = if (settings.grid) gridSpacing(camera.zoom) else "Grid off"
        if (scaleText.text.toString() != scale) scaleText.text = scale
        scaleText.contentDescription = if (settings.grid) "$scale. Tap to hide the grid." else "Grid off. Tap to show the grid."
        updateGridStyle()
        compass.rotation = camera.rotation
        updateGpsReadout()
    }

    private fun publishViewport() {
        if (map.width == 0 || map.height == 0) return
        updateMapCredit(model.state.value)
        if (terrainActive) {
            terrainCamera?.let { model.updateViewport(Viewport(it.areas, it.map.zoom)) }
            saveCamera()
            return
        }
        model.updateViewport(Viewport(mapAreas(), map.zoomLevelDouble))
        saveCamera()
    }

    private fun mapAreas(): List<Area> {
        val box = map.boundingBox
        val west = box.lonWest.coerceIn(-180.0, 180.0)
        val east = box.lonEast.coerceIn(-180.0, 180.0)
        val south = box.latSouth.coerceIn(-90.0, 90.0)
        val north = box.latNorth.coerceIn(-90.0, 90.0)
        return if (east > west) listOf(Area(west, south, east, north)) else buildList {
            if (west < 180.0) add(Area(west, south, 180.0, north))
            if (east > -180.0) add(Area(-180.0, south, east, north))
        }
    }

    private fun updateStreetDetail() {
        if (terrainActive || map.width == 0 || map.height == 0) return
        val state = model.state.value
        val zoom = map.zoomLevelDouble
        val areas = if (zoom >= STREET_DETAIL_ZOOM) mapAreas() else emptyList()
        streets.update(areas, zoom, state.settings.basemap, state.settings.cacheOnly || !state.online)
        updateGridStyle()
    }

    private fun updateGridStyle() {
        val zoom = map.zoomLevelDouble
        val style = when {
            terrainActive || zoom < STREET_DETAIL_ZOOM -> 0
            streets.paintsStreetMap && zoom >= 21.0 -> 1
            streets.paintsStreetMap -> 2
            zoom >= 19.0 -> 3
            else -> 0
        }
        if (gridStyle == style) return
        gridStyle = style
        grid.setColorFilter(when (style) {
            1 -> STREET_GRID_FINE
            2 -> STREET_GRID_SHADE
            3 -> IMAGERY_GRID_SHADE
            else -> null
        })
    }

    private fun saveCamera() {
        if (map.width == 0 || map.height == 0 || beforeSample != null) return
        model.saveCamera(currentCamera())
    }

    private fun currentCamera(): MapCamera = if (terrainActive && terrainCamera != null) {
        checkNotNull(terrainCamera).map
    } else {
        MapCamera(map.mapCenter.toCoordinate(), map.zoomLevelDouble, map.mapOrientation)
    }

    private fun checkMapTiles() {
        if (terrainActive) return
        val tiles = map.overlayManager.tilesOverlay.tileStates
        mapMissing = tiles.total > 0 && tiles.notFound == tiles.total
        updateMapMessage()
    }

    private fun updateMapMessage() {
        val state = model.state.value
        val offline = state.settings.cacheOnly || !state.online
        val message = when {
            terrainActive && !terrainReady -> "Preparing terrain…"
            terrainActive && beforeSample != null -> ""
            terrainActive && offline -> "Cached terrain only"
            terrainActive -> ""
            streets.paintsStreetMap -> ""
            !mapMissing -> ""
            streets.loading -> if (offline) "Loading cached street detail…" else "Loading street detail…"
            offline -> "No cached base tiles here"
            !state.networkValidated -> "Base tiles unavailable"
            else -> "Waiting for base tiles"
        }
        if (message == lastMapMessage) return
        lastMapMessage = message
        mapMessage.text = message
        mapMessage.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun goToSearch() {
        val destination = try {
            MgrsCoordinates.search(search.text.toString())
        } catch (error: Exception) {
            searchError.text = "Enter a valid MGRS reference, such as 19T CG 3070 9073."
            searchError.visibility = View.VISIBLE
            search.requestFocus()
            return
        }
        searchError.visibility = View.GONE
        search.setText(destination.text)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
        setFollowing(false)
        fixOverlay.destination = destination.point
        moveMap(destination.point, destination.zoom)
        if (terrainActive) refreshTerrain(model.state.value)
        map.invalidate()
    }

    private fun postNetworkCheck() = handler.post { if (networkRegistered) updateNetwork() }.let { Unit }

    private fun updateNetwork() {
        val network = connectivity.activeNetwork
        val capabilities = connectivity.getNetworkCapabilities(network)
        model.setNetwork(
            online = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        )
    }

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun anyLocationProviderOn() = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
        locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

    private fun requestLocate() {
        if (!hasLocationPermission()) {
            permissionRequest.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        if (!anyLocationProviderOn()) {
            AlertDialog.Builder(this).setTitle("Location is off")
                .setMessage("Turn on device location for the GPS readout.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open settings") { _, _ -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                .show()
            return
        }
        if (following) {
            setFollowing(false)
            return
        }
        setFollowing(true)
        startLocation()
        val current = location
        if (current == null) {
            toast("Waiting for a location fix")
        } else {
            flyToFix(current, zoom = true)
        }
    }

    @Suppress("MissingPermission")
    private fun startLocation() {
        if (!hasLocationPermission()) {
            clearFix()
            setFollowing(false)
            return
        }
        if (!receiving) {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            for (provider in providers.filter { it in locationManager.allProviders }) {
                try {
                    locationManager.requestLocationUpdates(provider, 2_000L, 2f, locationListener, Looper.getMainLooper())
                    receiving = true
                    locationManager.getLastKnownLocation(provider)?.takeIf {
                        ageMillis(it) < 120_000
                    }?.let(::acceptLocation)
                } catch (_: SecurityException) {
                    // Approximate permission can restrict a provider. The other provider can still supply a fix.
                } catch (_: IllegalArgumentException) {
                    // Some devices omit network or satellite location.
                }
            }
        }
        if (!anyLocationProviderOn() || location?.let { ageMillis(it) > 120_000 } == true) clearFix()
        updateGpsReadout()
    }

    private fun acceptLocation(new: Location) {
        if (!hasLocationPermission() || new.latitude !in -90.0..90.0 || new.longitude !in -180.0..180.0) return
        val old = location
        if (old != null) {
            val delta = (new.elapsedRealtimeNanos - old.elapsedRealtimeNanos) / 1_000_000
            if (delta < -30_000 || delta < 30_000 && new.accuracy > old.accuracy + 40f) return
        }
        location = new
        fixOverlay.location = LocationFix(Coordinate(new.latitude, new.longitude), new.accuracy)
        if (following) flyToFix(new, zoom = old == null)
        updateGpsReadout()
        if (terrainActive) refreshTerrain(model.state.value)
        map.invalidate()
    }

    private fun clearFix() {
        location = null
        fixOverlay.location = null
        if (terrainActive) refreshTerrain(model.state.value)
        map.invalidate()
    }

    private fun flyToFix(fix: Location, zoom: Boolean) {
        val initial = currentCamera().zoom
        moveMap(Coordinate(fix.latitude.coerceIn(-85.05, 85.05), fix.longitude), if (zoom) maxOf(initial, 16.0) else initial)
    }

    private fun setFollowing(enabled: Boolean) {
        following = enabled
        locateButton.background = controlBackground(enabled)
        locateButton.setTextColor(if (enabled) BACKGROUND else PRIMARY)
        locateButton.contentDescription = if (enabled) "Stop following my location" else "Find and follow my location"
    }

    private fun updateGpsReadout() {
        val current = location
        val text = when {
            current != null -> MgrsCoordinates.at(Coordinate(current.latitude, current.longitude),
                model.state.value.settings.precision) ?: "Outside UTM coverage"
            !hasLocationPermission() -> "Enable location"
            !anyLocationProviderOn() -> "Location is off"
            else -> "Acquiring position"
        }
        val detail = if (current?.hasAccuracy() == true) "±${current.accuracy.roundToInt()} m" else ""
        if (gpsText.text.toString() != text) gpsText.text = text
        if (gpsDetail.text.toString() != detail) gpsDetail.text = detail
    }

    private fun ageMillis(fix: Location) = (SystemClock.elapsedRealtimeNanos() - fix.elapsedRealtimeNanos) / 1_000_000

    private fun showWaypoints() {
        val points = model.state.value.waypoints
        val (scroll, content) = waypointForm()
        val dialog = AlertDialog.Builder(this).setTitle("Waypoints").setView(scroll)
            .setPositiveButton("Done", null).create()

        fun action(label: String, onClick: () -> Unit) {
            content.addView(button(label, label, false) {
                dialog.dismiss()
                onClick()
            }, LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(6) })
        }

        action("Mark map center") { editWaypoint(currentCamera().point) }
        if (freshGpsPoint() != null) {
            action("Mark GPS position") {
                freshGpsPoint()?.let { editWaypoint(it) } ?: toast("Wait for a current GPS fix.")
            }
        }
        if (points.isNotEmpty()) {
            action("Export GeoJSON") { exportPicker.launch("GridField-waypoints.geojson") }
            points.forEach { waypoint ->
                val item = row().apply {
                    minimumHeight = px(55)
                    setPadding(px(8), px(4), px(8), px(4))
                    background = controlBackground(false)
                    contentDescription = "${waypoint.title}, ${waypoint.symbol.title}"
                    setOnClickListener {
                        dialog.dismiss()
                        showWaypoint(waypoint)
                    }
                    isFocusable = true
                }
                item.addView(ImageView(this).apply {
                    setImageDrawable(WaypointIcon(waypoint.symbol, density))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(px(25), px(29)))
                val captions = column().apply {
                    setPadding(px(10), 0, 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
                captions.addView(txt(waypoint.title, 15, PRIMARY, bold = true))
                captions.addView(txt(waypointCoordinate(waypoint.point), 12, MUTED, mono = true))
                item.addView(captions, LinearLayout.LayoutParams(-1, -2))
                content.addView(item, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
            }
        } else {
            content.addView(txt("Long-press the map to place a waypoint at any visible location.", 14, MUTED)
                .apply { setPadding(0, px(15), 0, px(5)) })
        }
        dialog.show()
    }

    private fun editWaypoint(point: Coordinate, existing: Waypoint? = null) {
        val (scroll, content) = waypointForm()
        content.addView(txt(waypointCoordinate(point), 15, ACCENT, mono = true))
        val name = waypointInput("Name", existing?.title, 80, false)
        val notes = waypointInput("Notes", existing?.notes, 1000, true)
        val symbols = WaypointSymbol.entries
        val adapter = object : ArrayAdapter<WaypointSymbol>(this, android.R.layout.simple_spinner_item, symbols) {
            private fun decorate(row: View, position: Int): View {
                val text = row as TextView
                val symbol = symbols[position]
                text.text = symbol.title
                val icon = WaypointIcon(symbol, density).apply { setBounds(0, 0, px(23), px(26)) }
                text.setCompoundDrawablesRelative(icon, null, null, null)
                text.compoundDrawablePadding = px(8)
                text.minHeight = px(48)
                text.gravity = Gravity.CENTER_VERTICAL
                return text
            }

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                decorate(super.getView(position, convertView, parent), position)

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
                decorate(super.getDropDownView(position, convertView, parent), position)
        }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val symbolPicker = Spinner(this, Spinner.MODE_DROPDOWN).apply {
            this.adapter = adapter
            contentDescription = "Map symbol"
            setSelection((existing?.symbol ?: WaypointSymbol.PIN).ordinal)
        }
        content.addView(name)
        content.addView(txt("Symbol", 13, MUTED).apply { setPadding(0, px(8), 0, 0) })
        content.addView(symbolPicker, LinearLayout.LayoutParams(-1, px(49)))
        content.addView(notes)
        content.isFocusableInTouchMode = true
        content.requestFocus()
        val dialog = AlertDialog.Builder(this).setTitle(if (existing == null) "New waypoint" else "Edit waypoint")
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                model.saveWaypoint(existing, point, name.text.toString(), notes.text.toString(),
                    symbols[symbolPicker.selectedItemPosition])
            }.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
    }

    private fun showWaypoint(waypoint: Waypoint) {
        val (scroll, content) = waypointForm()
        val iconRow = row()
        iconRow.addView(ImageView(this).apply { setImageDrawable(WaypointIcon(waypoint.symbol, density)) },
            LinearLayout.LayoutParams(px(25), px(29)))
        iconRow.addView(txt(waypoint.symbol.title, 14, MUTED).apply { setPadding(px(7), 0, 0, 0) })
        content.addView(iconRow)
        val coordinate = waypointCoordinate(waypoint.point)
        content.addView(txt(coordinate, 16, ACCENT, mono = true).apply { setPadding(0, px(6), 0, px(6)) })
        if (waypoint.notes.isNotEmpty()) {
            content.addView(txt(waypoint.notes, 15, PRIMARY).apply { setPadding(0, px(2), 0, px(7)) })
        }
        val dialog = AlertDialog.Builder(this).setTitle(waypoint.title).setView(scroll)
            .setNegativeButton("Close", null)
            .setNeutralButton("Edit") { _, _ -> editWaypoint(waypoint.point, waypoint) }
            .setPositiveButton("Go to") { _, _ ->
                setFollowing(false)
                model.updateSettings { it.copy(waypointsVisible = true) }
                moveMap(waypoint.point, maxOf(16.0, currentCamera().zoom))
            }.create()
        content.addView(button("Copy coordinates", "Copy waypoint coordinates", false) {
            copyCoordinate("Waypoint coordinates", coordinate)
        }, LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(6) })
        content.addView(button("Delete waypoint", "Delete waypoint", false) {
            dialog.dismiss()
            AlertDialog.Builder(this).setTitle("Delete waypoint?")
                .setMessage(waypoint.title)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete") { _, _ -> model.deleteWaypoint(waypoint) }
                .show()
        }, LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(6) })
        dialog.show()
    }

    private fun waypointForm(): Pair<ScrollView, LinearLayout> {
        val content = column().apply { setPadding(px(21), px(6), px(21), px(12)) }
        return ScrollView(this).apply { addView(content) } to content
    }

    private fun waypointInput(label: String, initial: String?, limit: Int, multiline: Boolean) = EditText(this).apply {
        hint = label
        filters = arrayOf(InputFilter.LengthFilter(limit))
        if (!multiline) setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        minLines = if (multiline) 2 else 1
        maxLines = if (multiline) 5 else 1
        minHeight = px(48)
        setText(initial.orEmpty())
    }

    private fun waypointCoordinate(point: Coordinate) =
        MgrsCoordinates.at(point, model.state.value.settings.precision)
            ?: String.format(Locale.ROOT, "%.6f, %.6f", point.lat, point.lon)

    private fun freshGpsPoint(): Coordinate? = location?.takeIf { ageMillis(it) in 0L..120_000L }
        ?.let { Coordinate(it.latitude, it.longitude) }

    private fun org.osmdroid.api.IGeoPoint.toCoordinate() =
        Coordinate(latitude.coerceIn(-90.0, 90.0), normalizeLon(longitude))

    private fun showSettings() {
        val scroll = ScrollView(this)
        val content = column().apply { setPadding(px(21), px(5), px(21), px(12)) }
        scroll.addView(content)
        val current = model.state.value
        val settings = current.settings

        content.addView(section("BASE MAP"))
        val basemaps = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val choices = BaseMap.entries.associateBy { View.generateViewId() }
        choices.forEach { (key, base) ->
            basemaps.addView(RadioButton(this).apply {
                id = key
                text = base.label
                minHeight = px(48)
                buttonTintList = checkTint()
            }, RadioGroup.LayoutParams(-1, -2))
            if (settings.basemap == base) basemaps.check(key)
        }
        basemaps.setOnCheckedChangeListener { _, id ->
            choices[id]?.let { base -> model.updateSettings { it.copy(basemap = base) } }
        }
        content.addView(basemaps)

        content.addView(section("MGRS"))
        content.addView(toggle("Grid overlay", settings.grid) { on -> model.updateSettings { it.copy(grid = on) } })
        content.addView(txt("Coordinate precision", 13, MUTED))
        val precisionGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val precisions = listOf(4, 6, 8, 10).associateBy { View.generateViewId() }
        precisions.forEach { (key, digits) ->
            precisionGroup.addView(RadioButton(this).apply {
                id = key
                text = digits.toString()
                contentDescription = "$digits digits"
                buttonTintList = checkTint()
                minHeight = px(48)
                setTextSize(14f)
            }, RadioGroup.LayoutParams(0, -2, 1f))
            if (settings.precision == digits) precisionGroup.check(key)
        }
        precisionGroup.setOnCheckedChangeListener { _, id ->
            precisions[id]?.let { digits -> model.updateSettings { it.copy(precision = digits) } }
        }
        content.addView(precisionGroup)

        content.addView(section("OVERLAYS"))
        listOf(Layer.PARCEL to "Public parcels", Layer.LANDMARK to "OSM landmarks",
            Layer.ROAD to "OSM roads", Layer.BUILDING to "OSM buildings", Layer.IMPORT to "Imported overlays"
        ).forEach { (layer, label) ->
            content.addView(toggle(label, layer in settings.layers) { on ->
                model.updateSettings { it.copy(layers = if (on) it.layers + layer else it.layers - layer) }
            })
        }
        content.addView(toggle("Saved waypoints", settings.waypointsVisible) { on ->
            model.updateSettings { it.copy(waypointsVisible = on) }
        })
        content.addView(toggle("Parcel labels", settings.parcelLabels) { on ->
            model.updateSettings { it.copy(parcelLabels = on) }
        })
        content.addView(toggle("Owner and acreage on labels", settings.detailedLabels) { on ->
            model.updateSettings { it.copy(detailedLabels = on) }
        })
        content.addView(section("OFFLINE"))
        content.addView(toggle("Use cached map data only", settings.cacheOnly) { on ->
            model.updateSettings { it.copy(cacheOnly = on) }
        })

        val dialog = AlertDialog.Builder(this).setTitle("Layers and settings").setView(scroll)
            .setPositiveButton("Done", null).create()
        content.addView(button("Import KML, KMZ or GeoJSON", "Import a map overlay", false) {
            dialog.dismiss()
            filePicker.launch(arrayOf("*/*"))
        }, LinearLayout.LayoutParams(-1, px(49)).apply { topMargin = px(9) })
        if (current.imports.isNotEmpty()) {
            content.addView(section("IMPORTED FILES"))
            current.imports.forEach { imported ->
                content.addView(button(imported.name, "Zoom to ${imported.name}", false) {
                    model.updateSettings { it.copy(layers = it.layers + Layer.IMPORT) }
                    dialog.dismiss()
                    showImported(imported)
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(5) })
            }
        }
        dialog.show()
    }

    private fun showFeature(feature: Feature) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = column().apply {
            background = panel(PANEL, 18, BORDER)
            setPadding(px(18), px(15), px(18), px(12))
        }
        val header = row()
        header.addView(txt(feature.title, 19, PRIMARY, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("Close", "Close feature details", false) { dialog.dismiss() },
            LinearLayout.LayoutParams(px(72), px(48)).apply { marginStart = px(10) })
        body.addView(header)
        body.addView(txt(feature.source, 12, ACCENT, bold = true))
        val scroll = ScrollView(this)
        val fields = column()
        feature.attributes.entries.take(45).forEach { (key, value) ->
            fields.addView(txt(key.replace('_', ' '), 12, MUTED, bold = true).apply {
                setPadding(0, px(10), 0, px(2))
            })
            fields.addView(txt(value.take(1200), 15, PRIMARY).apply { setTextIsSelectable(true) })
        }
        if (feature.attributes.isEmpty()) fields.addView(txt("No attributes published", 14, MUTED).apply {
            setPadding(0, px(10), 0, 0)
        })
        scroll.addView(fields)
        val estimated = minOf(px(340), maxOf(px(74), feature.attributes.size * px(58)))
        body.addView(scroll, LinearLayout.LayoutParams(-1, minOf(estimated, (root.height * 0.48).toInt().coerceAtLeast(px(74)))))
        dialog.setContentView(body)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun showImported(layer: ImportedLayer) = zoomTo(
        layer.features.asSequence().flatMap { it.shapes.asSequence() }.flatMap { shape ->
            when (shape) {
                is Shape.Pin -> sequenceOf(shape.point)
                is Shape.Line -> shape.points.asSequence()
                is Shape.Polygon -> shape.rings.asSequence().flatten()
            }
        }.toList())

    private fun zoomTo(points: List<Coordinate>) {
        if (points.isEmpty()) return
        setFollowing(false)

        val north = points.maxOf(Coordinate::lat).coerceIn(-85.05, 85.05)
        val south = points.minOf(Coordinate::lat).coerceIn(-85.05, 85.05)
        val east = points.maxOf(Coordinate::lon)
        val west = points.minOf(Coordinate::lon)
        if (terrainActive) {
            val point = Coordinate((north + south) / 2, (east + west) / 2)
            val span = maxOf(north - south, east - west)
            val zoom = if (span <= 0.00002) 17.0 else (kotlin.math.log2(360.0 / span) - 0.7).coerceIn(2.0, 19.0)
            moveMap(point, zoom)
            return
        }
        if (abs(north - south) < 0.00002 && abs(east - west) < 0.00002) {
            map.controller.setZoom(17.0)
            map.controller.setCenter(Coordinate(north, west).geo())
        } else {
            map.setMapOrientation(0f)
            val pad = minOf(px(66), map.width / 5, map.height / 5)
            val bounds = BoundingBox(maxOf(north, south + 0.00002), maxOf(east, west + 0.00002), south, west)
            map.zoomToBoundingBox(bounds, false, pad, 19.0, null)
        }
        moved()
    }

    private fun copyMgrs(value: String) {
        if (!value.firstOrNull().let { it != null && it.isDigit() }) return
        copyCoordinate("MGRS", value)
    }

    private fun copyCoordinate(label: String, value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
        if (android.os.Build.VERSION.SDK_INT < 33) toast("Coordinates copied")
    }

    private fun section(label: String) = txt(label, 11, ACCENT, bold = true).apply {
        letterSpacing = 0.08f
        setPadding(0, px(16), 0, px(3))
    }

    private fun toggle(label: String, active: Boolean, action: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        isChecked = active
        minHeight = px(48)
        showText = false
        thumbTintList = checkTint()
        setTextColor(PRIMARY)
        setOnCheckedChangeListener { _, on -> action(on) }
    }

    private fun checkTint() = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(ACCENT, MUTED)
    )

    private fun toast(text: String, long: Boolean = false) =
        Toast.makeText(this, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    private fun px(dp: Int) = (dp * density).roundToInt()

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun txt(content: String, size: Int, color: Int, bold: Boolean = false, mono: Boolean = false) =
        TextView(this).apply {
            text = content
            textSize = size.toFloat()
            setTextColor(color)
            typeface = Typeface.create(if (mono) "monospace" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun panel(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = px(radius).toFloat()
        if (stroke != null) setStroke(px(1), stroke)
    }

    private fun controlBackground(filled: Boolean) = RippleDrawable(
        ColorStateList.valueOf(if (filled) 0x31121915 else 0x45CCF584),
        panel(if (filled) ACCENT else PANEL, 9, if (filled) null else BORDER),
        null
    )

    private fun button(title: String, description: String, filled: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = title
            contentDescription = description
            isAllCaps = false
            setTextColor(if (filled) BACKGROUND else PRIMARY)
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            minimumWidth = 0
            minimumHeight = px(43)
            minWidth = 0
            minHeight = 0
            setPadding(px(6), px(5), px(6), px(5))
            background = controlBackground(filled)
            stateListAnimator = null
            setOnClickListener { action() }
        }

    private fun overlayParams(width: Int, height: Int, gravity: Int, margin: Int) =
        FrameLayout.LayoutParams(width, height, gravity).apply {
            setMargins(px(margin), px(margin), px(margin), px(margin))
        }

    private fun normalizeLon(lon: Double) = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

    private companion object {
        val STREET_GRID_FINE = tintedStreetGrid(0.18f)
        val STREET_GRID_SHADE = tintedStreetGrid(0.48f)
        val IMAGERY_GRID_SHADE = ColorMatrixColorFilter(floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 0.54f, 0f
        ))
        fun tintedStreetGrid(alpha: Float) = ColorMatrixColorFilter(floatArrayOf(
            0f, 0f, 0f, 0f, 29f,
            0f, 0f, 0f, 0f, 93f,
            0f, 0f, 0f, 0f, 71f,
            0f, 0f, 0f, alpha, 0f
        ))

        val BACKGROUND = 0xFF101713.toInt()
        val PANEL = 0xFF19251D.toInt()
        val BORDER = 0xFF354B3D.toInt()
        val PRIMARY = 0xFFF1F4E9.toInt()
        val MUTED = 0xFFAEBEB1.toInt()
        val ACCENT = 0xFFCCF584.toInt()
    }
}
