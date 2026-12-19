package org.gridfield.app.map

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import org.gridfield.app.data.Waypoint
import org.gridfield.app.data.WaypointSymbol
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import kotlin.math.roundToInt

internal class WaypointOverlay(private val map: MapView, private val onTap: (Waypoint) -> Unit) {
    val markers = FolderOverlay()
    val labels = FeatureLabels(map.resources.displayMetrics.density)
    private var plotted: List<Waypoint> = emptyList()

    fun render(points: List<Waypoint>, visible: Boolean) {
        markers.isEnabled = visible
        labels.isEnabled = visible
        if (points == plotted) return
        plotted = points
        markers.items.forEach { it.onDetach(map) }
        markers.items.clear()
        val density = map.resources.displayMetrics.density
        points.forEach { waypoint ->
            val marker = Marker(map).apply {
                position = waypoint.point.geo()
                title = waypoint.title
                icon = WaypointIcon(waypoint.symbol, density)
                infoWindow = null
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ -> onTap(waypoint); true }
            }
            markers.items.add(marker)
        }
        labels.entries = points.map {
            FeatureLabel(it.point.geo(), it.title, null, 15.0, 15.0, offsetDp = 41f)
        }
    }
}

internal class WaypointIcon(private val symbol: WaypointSymbol, density: Float) : Drawable() {
    private val width = (36 * density).roundToInt()
    private val height = (41 * density).roundToInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var opacity = 255

    private val outline = Path().apply {
        moveTo(18f, 38f)
        lineTo(9f, 27f)
        cubicTo(-3f, 17f, 4f, 2f, 18f, 2f)
        cubicTo(32f, 2f, 39f, 17f, 27f, 27f)
        close()
    }

    private val color = when (symbol) {
        WaypointSymbol.PIN -> 0xFFCCF584.toInt()
        WaypointSymbol.TRAILHEAD -> 0xFF91D67E.toInt()
        WaypointSymbol.CAMP -> 0xFFFFC27A.toInt()
        WaypointSymbol.SHELTER -> 0xFFC9BDF6.toInt()
        WaypointSymbol.WATER -> 0xFF78DFF7.toInt()
        WaypointSymbol.HAZARD -> 0xFFFFD15B.toInt()
        WaypointSymbol.FIRST_AID -> 0xFFFFA6A8.toInt()
        WaypointSymbol.PARKING -> 0xFFB4C7FF.toInt()
        WaypointSymbol.VIEWPOINT -> 0xFF9BE5CC.toInt()
    }

    override fun getIntrinsicWidth() = width
    override fun getIntrinsicHeight() = height

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 36f, bounds.height() / 41f)

        fill(0xFF14221A.toInt())
        canvas.drawPath(outline, paint)
        stroke(color, 1.6f)
        canvas.drawPath(outline, paint)
        stroke(color, 1.8f)
        when (symbol) {
            WaypointSymbol.PIN -> {
                canvas.drawCircle(18f, 15.7f, 5.5f, paint)
                fill(color)
                canvas.drawCircle(18f, 15.7f, 1.8f, paint)
            }
            WaypointSymbol.TRAILHEAD -> {
                path(canvas, 9.5f, 22f, 15.4f, 11f, 19.4f, 18.3f, 21.5f, 14.2f, 26.5f, 22f)
            }
            WaypointSymbol.CAMP -> {
                path(canvas, 10f, 22f, 18f, 9.8f, 26f, 22f, 10f, 22f)
                path(canvas, 15.2f, 22f, 18f, 17.2f, 20.8f, 22f)
            }
            WaypointSymbol.SHELTER -> {
                path(canvas, 9.7f, 15.6f, 18f, 9.6f, 26.3f, 15.6f)
                path(canvas, 12.1f, 14.6f, 12.1f, 22.2f, 23.9f, 22.2f, 23.9f, 14.6f)
            }
            WaypointSymbol.WATER -> {
                val drop = Path().apply {
                    moveTo(18f, 8.9f)
                    cubicTo(16.5f, 12.2f, 12.4f, 15.8f, 12.4f, 18.8f)
                    cubicTo(12.4f, 25.6f, 23.6f, 25.6f, 23.6f, 18.8f)
                    cubicTo(23.6f, 15.8f, 19.5f, 12.2f, 18f, 8.9f)
                    close()
                }
                canvas.drawPath(drop, paint)
            }
            WaypointSymbol.HAZARD -> {
                path(canvas, 9.8f, 23f, 18f, 9.3f, 26.2f, 23f, 9.8f, 23f)
                canvas.drawLine(18f, 14.5f, 18f, 17.8f, paint)
                fill(color)
                canvas.drawCircle(18f, 20.1f, 0.9f, paint)
            }
            WaypointSymbol.FIRST_AID -> {
                stroke(color, 3f)
                canvas.drawLine(12f, 16.3f, 24f, 16.3f, paint)
                canvas.drawLine(18f, 10.3f, 18f, 22.3f, paint)
            }
            WaypointSymbol.PARKING -> {
                fill(color)
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = 17f
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText("P", 18f, 22.4f, paint)
            }
            WaypointSymbol.VIEWPOINT -> {
                val eye = Path().apply {
                    moveTo(9f, 16f)
                    quadTo(18f, 5.8f, 27f, 16f)
                    quadTo(18f, 26.2f, 9f, 16f)
                    close()
                }
                canvas.drawPath(eye, paint)
                fill(color)
                canvas.drawCircle(18f, 16f, 2.7f, paint)
            }
        }
        canvas.restore()
    }

    private fun path(canvas: Canvas, vararg coords: Float) {
        val path = Path().apply {
            moveTo(coords[0], coords[1])
            for (i in 2 until coords.size step 2) lineTo(coords[i], coords[i + 1])
        }
        canvas.drawPath(path, paint)
    }

    private fun fill(color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = opacity
    }

    private fun stroke(color: Int, width: Float) {
        fill(color)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
    }

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
