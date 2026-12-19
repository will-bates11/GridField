package org.gridfield.app.map

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.gridfield.app.data.Area
import org.gridfield.app.data.OsmTile
import org.gridfield.app.data.OsmTileStore
import org.locationtech.jts.geom.Envelope
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

internal class StreetDetailOverlay(
    context: Context,
    private val invalidate: () -> Unit
) : Overlay() {
    private val density = context.resources.displayMetrics.density
    private val source = OsmTileStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cache = LruCache<OsmTile, StreetScene>(12)
    private val missing = LruCache<OsmTile, Long>(24)
    private var load: Job? = null
    private var requested = emptyList<OsmTile>()
    private var scenes = emptyMap<OsmTile, StreetScene>()
    private var offline = false
    private var base = BaseMap.STREET

    val paintsStreetMap: Boolean get() = base == BaseMap.STREET && scenes.isNotEmpty()
    val loading: Boolean get() = load?.isActive == true

    fun update(areas: List<Area>, zoom: Double, basemap: BaseMap, useCacheOnly: Boolean) {
        base = basemap
        if (useCacheOnly != offline) missing.evictAll()
        val sameConnection = useCacheOnly == offline
        offline = useCacheOnly
        val next = if (zoom < STREET_DETAIL_ZOOM) emptyList() else
            areas.flatMap { OsmTile.covering(it, STREET_SOURCE_ZOOM) }.distinct().take(12)
        val now = SystemClock.elapsedRealtime()
        val fetch = next.filter { cache.get(it) == null && (missing.get(it) ?: 0L) <= now }
        if (sameConnection && next == requested && (loading || fetch.isEmpty())) return

        requested = next
        load?.cancel()
        load = null
        scenes = next.mapNotNull { tile -> cache.get(tile)?.let { tile to it } }.toMap()
        if (fetch.isNotEmpty()) {
            load = scope.launch {
                fetch.map { tile ->
                    async {
                        val scene = try {
                            val bytes = source.tile(tile, useCacheOnly)?.bytes
                            if (bytes == null) null else withContext(Dispatchers.Default) { StreetScene.decode(tile, bytes) }
                        } catch (failure: Exception) {
                            if (failure is CancellationException) throw failure
                            null
                        }

                        if (scene != null) {
                            cache.put(tile, scene)
                            if (tile in requested) scenes = scenes + (tile to scene)
                        } else {
                            missing.put(tile, SystemClock.elapsedRealtime() + 20_000L)
                        }
                        invalidate()
                    }
                }.awaitAll()
                load = null
                invalidate()
            }
        }
        invalidate()
    }

    override fun onDetach(mapView: MapView) {
        scope.cancel()
        cache.evictAll()
    }

    override fun draw(canvas: Canvas, projection: Projection) {
        val zoom = projection.zoomLevel
        if (zoom < STREET_DETAIL_ZOOM || scenes.isEmpty()) return
        val views = scenes.values.mapNotNull { visibleTile(it, projection) }
        if (base == BaseMap.STREET) {
            for (view in views) drawTile(canvas, view, zoom)
        }
        drawLabels(canvas, projection, views, zoom, base == BaseMap.STREET)
    }

    private data class SceneView(
        val scene: StreetScene,
        val origin: Point,
        val scale: Float,
        val query: Envelope
    )

    private fun visibleTile(scene: StreetScene, projection: Projection): SceneView? {
        val tile = scene.tile
        val pixelSize = projection.worldMapSize / (1 shl tile.z)
        val origin = projection.toPixels(tile.at(0.0, 0.0, 1).geo(), Point())
        val scale = pixelSize.toFloat() / STREET_EXTENT
        val screen = projection.screenRect
        val left = (screen.left - origin.x) / scale
        val top = (screen.top - origin.y) / scale
        val right = (screen.right - origin.x) / scale
        val bottom = (screen.bottom - origin.y) / scale
        if (right <= 0 || bottom <= 0 || left >= STREET_EXTENT || top >= STREET_EXTENT) return null
        val padding = (35 * density / scale).toDouble()
        val query = Envelope(left - padding, right + padding, top - padding, bottom + padding)
        return SceneView(scene, origin, scale, query)
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
    }
    private val regular = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val place = Typeface.create("sans-serif", Typeface.ITALIC)
    private val small = Typeface.create("sans-serif", Typeface.NORMAL)

    private fun drawTile(canvas: Canvas, view: SceneView, zoom: Double) {
        val byStyle = view.scene.paths(view.query).groupBy(StreetPath::style)
        canvas.save()
        canvas.translate(view.origin.x.toFloat(), view.origin.y.toFloat())
        canvas.scale(view.scale, view.scale)
        canvas.clipRect(0f, 0f, STREET_EXTENT, STREET_EXTENT)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFECEFE7.toInt()
        canvas.drawRect(0f, 0f, STREET_EXTENT, STREET_EXTENT, paint)

        fun surface(type: StreetPaint, color: Int, outline: Int? = null) {
            paint.color = color
            paint.style = Paint.Style.FILL
            byStyle[type].orEmpty().filter(StreetPath::closed).forEach { canvas.drawPath(it.path, paint) }
            if (outline != null) {
                paint.color = outline
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (if (zoom >= 19.0) 0.9f else 0.5f) * density / view.scale
                byStyle[type].orEmpty().filter(StreetPath::closed).forEach { canvas.drawPath(it.path, paint) }
            }
        }
        surface(StreetPaint.PARK, 0xFFC9DEC7.toInt())
        surface(StreetPaint.WATER, 0xFFA5D0E0.toInt())
        surface(StreetPaint.BUILDING, 0xFFBAC8C2.toInt(), 0xFF899B94.toInt())

        val growth = 1.39.pow(zoom - STREET_DETAIL_ZOOM).toFloat()
        fun line(style: StreetPaint, width: Float, color: Int, dashed: Boolean = false) {
            paint.style = Paint.Style.STROKE
            paint.color = color
            paint.strokeWidth = width * density / view.scale
            paint.pathEffect = if (dashed) DashPathEffect(floatArrayOf(3.6f, 2.5f).map { it * density / view.scale }.toFloatArray(), 0f) else null
            byStyle[style].orEmpty().filterNot(StreetPath::closed).forEach { canvas.drawPath(it.path, paint) }
            paint.pathEffect = null
        }
        line(StreetPaint.STREAM, (1.4f * growth).coerceAtMost(8f), 0xFF85B9CC.toInt())
        line(StreetPaint.RAIL, (0.9f * growth).coerceAtMost(3.4f), 0xFF869991.toInt(), dashed = true)
        line(StreetPaint.TRACK, (1.05f * growth).coerceAtMost(4.5f), 0xFF668B77.toInt(), dashed = true)
        val roads = listOf(
            Road(StreetPaint.LOCAL, (2.55f * growth).coerceAtMost(30f), 0xFF8A9C94.toInt(), 0xFFFCFAF2.toInt()),
            Road(StreetPaint.MAIN, (4f * growth).coerceAtMost(45f), 0xFF9B886D.toInt(), 0xFFFFE1AD.toInt()),
            Road(StreetPaint.HIGHWAY, (5.4f * growth).coerceAtMost(59f), 0xFF9B8060.toInt(), 0xFFF6CA87.toInt())
        )
        // Casings precede fills so intersecting streets form clean junctions.
        for (road in roads) line(road.style, road.width + 1.7f, road.outline)
        for (road in roads) {
            line(road.style, road.width, road.fill)
            surface(road.style, road.fill, road.outline)
        }
        canvas.restore()
    }

    private data class Road(val style: StreetPaint, val width: Float, val outline: Int, val fill: Int)
    private data class LabelPosition(val x: Float, val y: Float, val angle: Float)

    private fun drawLabels(
        canvas: Canvas,
        projection: Projection,
        tiles: List<SceneView>,
        zoom: Double,
        solid: Boolean
    ) {
        val screen = projection.intrinsicScreenRect
        val inset = 7 * density
        val safe = RectF(screen.left + inset, screen.top + inset, screen.right - inset, screen.bottom - inset)
        val used = mutableListOf<RectF>()
        val names = mutableSetOf<String>()
        val transform = projection.scaleRotateCanvasMatrix
        val candidates = tiles.flatMap { view -> view.scene.labels(view.query).map { it to view } }
            .sortedBy { it.first.style.ordinal }
        canvas.save()
        canvas.concat(projection.invertedScaleRotateCanvasMatrix)
        for ((label, view) in candidates) {
            val road = label.style == StreetLabelType.MAIN || label.style == StreetLabelType.LOCAL
            if (label.style == StreetLabelType.ADDRESS && (zoom < 19.0 || !solid)) continue
            if (label.style == StreetLabelType.PLACE && !solid) continue
            if (road && label.text in names) continue
            labelPaint.typeface = when (label.style) {
                StreetLabelType.ADDRESS -> small
                StreetLabelType.PLACE -> place
                else -> regular
            }
            labelPaint.textSize = when (label.style) {
                StreetLabelType.MAIN -> 13.5f
                StreetLabelType.LOCAL -> if (zoom >= 18) 13f else 12f
                StreetLabelType.PLACE -> 12f
                StreetLabelType.ADDRESS -> 10.5f
            } * density
            val width = labelPaint.measureText(label.text)
            if (width < 1f || width > safe.width()) continue
            val points = FloatArray(label.path.size)
            for (index in points.indices step 2) {
                points[index] = view.origin.x + label.path[index] * view.scale
                points[index + 1] = view.origin.y + label.path[index + 1] * view.scale
            }
            transform.mapPoints(points)
            val position = position(points, safe, width, road) ?: continue
            val radians = Math.toRadians(position.angle.toDouble())
            val w = width / 2 + 4 * density
            val h = labelPaint.textSize * 0.62f + 2 * density
            val extentX = (abs(cos(radians)) * w + abs(sin(radians)) * h).toFloat()
            val extentY = (abs(sin(radians)) * w + abs(cos(radians)) * h).toFloat()
            val box = RectF(position.x - extentX, position.y - extentY, position.x + extentX, position.y + extentY)
            if (!safe.contains(box) || used.any { RectF.intersects(it, box) }) continue
            used += box
            if (road) names += label.text
            canvas.save()
            canvas.rotate(position.angle, position.x, position.y)
            val baseline = position.y - (labelPaint.ascent() + labelPaint.descent()) / 2
            labelPaint.style = Paint.Style.STROKE
            labelPaint.strokeWidth = (if (solid) 3.2f else 3.8f) * density
            labelPaint.color = if (solid) 0xF5F5F8ED.toInt() else 0xEF14251D.toInt()
            canvas.drawText(label.text, position.x, baseline, labelPaint)
            labelPaint.style = Paint.Style.FILL
            labelPaint.color = if (solid) 0xFF1D3532.toInt() else 0xFFF7F8EA.toInt()
            canvas.drawText(label.text, position.x, baseline, labelPaint)
            canvas.restore()
            if (used.size >= 60) break
        }
        canvas.restore()
    }

    private fun position(points: FloatArray, screen: RectF, width: Float, road: Boolean): LabelPosition? {
        if (points.isEmpty()) return null
        if (!road || points.size == 2) {
            val center = (points.size / 4) * 2
            return LabelPosition(points[center], points[center + 1], 0f)
        }

        var result: LabelPosition? = null
        var closest = Float.POSITIVE_INFINITY
        for (index in 0 until points.size - 2 step 2) {
            val x = points[index]
            val y = points[index + 1]
            val dx = points[index + 2] - x
            val dy = points[index + 3] - y
            val length = hypot(dx, dy)
            if (length < width * 0.8f) continue
            val margin = (width / (2 * length)).coerceAtMost(0.49f)
            val t = (((screen.centerX() - x) * dx + (screen.centerY() - y) * dy) / (length * length))
                .coerceIn(margin, 1f - margin)
            val centerX = x + t * dx
            val centerY = y + t * dy
            if (!screen.contains(centerX, centerY)) continue
            val score = hypot(centerX - screen.centerX(), centerY - screen.centerY())
            if (score >= closest) continue
            closest = score
            var angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            if (angle > 90f) angle -= 180f
            if (angle < -90f) angle += 180f
            result = LabelPosition(centerX, centerY, angle)
        }
        return result
    }
}
