package org.gridfield.app.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.Feature
import org.gridfield.app.data.Layer
import org.gridfield.app.data.Shape
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

internal fun Coordinate.geo() = GeoPoint(lat, lon)

internal class FeatureOverlays(
    private val map: MapView,
    private val show: (Feature) -> Unit
) {
    val geometry = FolderOverlay()
    val labels = FeatureLabels(map.resources.displayMetrics.density)
    private val density = map.resources.displayMetrics.density

    fun draw(features: List<Feature>, parcelLabels: Boolean, detailedLabels: Boolean) {
        geometry.items.forEach { it.onDetach(map) }
        geometry.items.clear()
        val annotations = mutableListOf<FeatureLabel>()

        val order = listOf(Layer.PARCEL, Layer.BUILDING, Layer.ROAD, Layer.LANDMARK, Layer.IMPORT)
        features.sortedBy { order.indexOf(it.layer) }.forEach { feature ->
            val color = colorFor(feature.layer)
            feature.shapes.forEachIndexed { index, shape ->
                val anchor = when (shape) {
                    is Shape.Pin -> {
                        geometry.items.add(Marker(map).apply {
                            position = shape.point.geo()
                            icon = markerIcon(color)
                            title = feature.title
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            infoWindow = null
                            setOnMarkerClickListener { _, _ -> show(feature); true }
                        })
                        shape.point.geo()
                    }
                    is Shape.Line -> {
                        val overlay = Polyline(map).apply {
                            setPoints(shape.points.map(Coordinate::geo))
                            outlinePaint.color = color
                            outlinePaint.strokeWidth = (if (feature.layer == Layer.ROAD) 2.3f else 3f) * density
                            outlinePaint.strokeCap = Paint.Cap.ROUND
                            infoWindow = null
                            setOnClickListener { _, _, _ -> show(feature); true }
                        }
                        geometry.items.add(overlay)
                        shape.points[shape.points.size / 2].geo()
                    }
                    is Shape.Polygon -> {
                        val overlay = Polygon(map).apply {
                            setPoints(shape.rings.first().map(Coordinate::geo))
                            holes = shape.rings.drop(1).map { ring -> ring.map(Coordinate::geo) }
                            outlinePaint.color = color
                            outlinePaint.strokeWidth = (if (feature.layer == Layer.BUILDING) 1.0f else 1.7f) * density
                            val alpha = if (feature.layer == Layer.LANDMARK) 0x38000000 else 0x25000000
                            fillPaint.color = (color and 0xFFFFFF) or alpha
                            infoWindow = null
                            setOnClickListener { _, _, _ -> show(feature); true }
                        }
                        geometry.items.add(overlay)
                        overlay.bounds.centerWithDateLine
                    }
                }
                if (index == 0) {
                    val label = when {
                        feature.layer == Layer.PARCEL && parcelLabels -> {
                            val apn = feature.attributes["APN"]
                            val details = if (detailedLabels) {
                                listOfNotNull(feature.attributes["Owner"], feature.attributes["Acres"]?.let { "$it ac" })
                                    .joinToString("  ·  ").takeIf(String::isNotBlank)
                            } else null
                            apn?.let { FeatureLabel(anchor, it, details, 17.0, 18.0) }
                        }
                        feature.layer == Layer.LANDMARK -> feature.attributes["name"]?.let {
                            FeatureLabel(anchor, it, null, 14.0, 14.0)
                        }
                        else -> null
                    }
                    if (label != null) annotations += label
                }
            }
        }
        labels.entries = annotations
        map.invalidate()
    }

    private fun markerIcon(tint: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(tint)
        setStroke((1.8f * density).toInt(), 0xFF15221C.toInt())
        setSize((15 * density).toInt(), (15 * density).toInt())
    }

    private fun colorFor(layer: Layer): Int = when (layer) {
        Layer.PARCEL -> 0xFFECB463.toInt()
        Layer.LANDMARK -> 0xFF60DCD1.toInt()
        Layer.ROAD -> 0xFFF2DB95.toInt()
        Layer.BUILDING -> 0xFFB0A8E1.toInt()
        Layer.IMPORT -> 0xFFFA91C5.toInt()
    }
}

internal data class FeatureLabel(
    val point: GeoPoint, val title: String, val detail: String?,
    val minZoom: Double, val detailZoom: Double, val offsetDp: Float = 8f
)

internal class FeatureLabels(private val density: Float) : Overlay() {
    var entries: List<FeatureLabel> = emptyList()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11 * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        setShadowLayer(2 * density, 0f, density, Color.BLACK)
    }
    private val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE31A231C.toInt() }

    override fun draw(canvas: Canvas, projection: Projection) {
        if (entries.isEmpty()) return
        val point = Point()
        val placed = mutableListOf<RectF>()
        val screen = projection.screenRect
        for ((anchor, title, detail, zoom, detailZoom, offsetDp) in entries) {
            if (projection.zoomLevel < zoom) continue
            projection.toPixels(anchor, point)
            if (!screen.contains(point.x, point.y)) continue
            val shortTitle = title.take(28)
            val shortDetail = detail?.take(34)?.takeIf { projection.zoomLevel >= detailZoom }
            val w = maxOf(paint.measureText(shortTitle), shortDetail?.let(paint::measureText) ?: 0f) / 2 + 4 * density
            val h = (if (shortDetail == null) 16 else 30) * density
            val x = point.x.toFloat()
            val y = point.y.toFloat() - offsetDp * density
            val rect = RectF(x - w, y - h, x + w, y)
            if (placed.any { RectF.intersects(it, rect) }) continue
            placed += rect
            canvas.save()
            canvas.rotate(-projection.orientation, x, y)
            canvas.drawRoundRect(rect, 3 * density, 3 * density, panel)
            canvas.drawText(shortTitle, x, rect.top + 12 * density, paint)
            if (shortDetail != null) canvas.drawText(shortDetail, x, rect.top + 25 * density, paint)
            canvas.restore()
            if (placed.size >= 32) break
        }
    }
}

internal data class LocationFix(val point: Coordinate, val accuracy: Float)

internal class FixOverlay(private val density: Float) : Overlay() {
    var location: LocationFix? = null
    var destination: Coordinate? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val point = Point()

    override fun draw(canvas: Canvas, projection: Projection) {
        destination?.let { target ->
            projection.toPixels(target.geo(), point)
            val x = point.x.toFloat()
            val y = point.y.toFloat()
            val size = 10 * density
            val path = Path().apply {
                moveTo(x, y - size)
                lineTo(x + size, y)
                lineTo(x, y + size)
                lineTo(x - size, y)
                close()
            }
            paint.color = 0xFF17241C.toInt()
            paint.style = Paint.Style.FILL
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.5f * density
            paint.color = 0xFFCCF584.toInt()
            canvas.drawPath(path, paint)
        }
        location?.let { fix ->
            projection.toPixels(fix.point.geo(), point)
            val x = point.x.toFloat()
            val y = point.y.toFloat()
            paint.style = Paint.Style.FILL
            if (fix.accuracy > 0 && fix.accuracy <= 30_000) {
                val radius = projection.metersToPixels(fix.accuracy)
                paint.color = 0x3857B7FF
                canvas.drawCircle(x, y, radius, paint)
            }
            paint.color = Color.WHITE
            canvas.drawCircle(x, y, 8 * density, paint)
            paint.color = 0xFF167CCA.toInt()
            canvas.drawCircle(x, y, 5.7f * density, paint)
        }
    }
}
