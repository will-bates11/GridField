package org.gridfield.app.map

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Point
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.GraphicKind
import org.gridfield.app.data.Mission
import org.gridfield.app.data.MissionGraphic
import org.gridfield.app.data.MissionItem
import org.gridfield.app.data.MissionSymbol
import org.gridfield.app.symbology.ControlMeasures
import org.gridfield.app.symbology.GraphicLayout
import org.gridfield.app.symbology.MeasureStyle
import org.gridfield.app.symbology.Sidc
import org.gridfield.app.symbology.SymbolLabels
import org.gridfield.app.symbology.SymbolRenderer
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.TileSystem
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal enum class DrawTool(val kind: GraphicKind?) {
    NONE(null),
    SYMBOL(null),
    LINE(GraphicKind.LINE),
    ARROW(GraphicKind.ARROW),
    AREA(GraphicKind.AREA),
    TEXT(null)
}

/**
 * Draws mission diagrams above the base map and turns touches into drawing
 * and editing. The active [tool] is the mode flag that keeps drawing from
 * fighting with map gestures: a tap adds a point, but a one finger drag still
 * pans and two fingers still zoom unless the drag starts on a point handle or
 * freehand drawing is on.
 */
internal class MissionOverlay(private val map: MapView, private val listener: Listener) : Overlay() {
    interface Listener {
        fun onDraftChanged()
        fun onShapeFinished(kind: GraphicKind, points: List<Coordinate>)
        fun onPlace(tool: DrawTool, point: Coordinate)
        fun onSelectionChanged()
        fun onItemEdited(item: MissionItem)
        fun onMessage(text: String)
    }

    private enum class Gesture { NONE, DRAG_DRAFT, STROKE, DRAG_VERTEX, DRAG_ITEM, SWALLOW }
    private data class SymbolKey(val sidc: String, val labels: SymbolLabels)

    private val density = map.resources.displayMetrics.density
    private val slop = 12f * density
    private val handleReach = 24f * density
    // Symbols shrink as the map zooms out, so an overview of a whole diagram stays readable.
    private val symbolScale: Float
        get() = 62f * density / 200f * (1f - 0.16f * (14.0 - map.zoomLevelDouble).toFloat()).coerceIn(0.5f, 1f)

    private val painters = HashMap<SymbolKey, SymbolPainter>()
    private val reuse = Point()

    var missions: List<Mission> = emptyList()
        set(value) {
            field = value
            editing = null
            if (selectedId != null && selected == null) {
                selectedId = null
                selectedVertex = null
                listener.onSelectionChanged()
            }
            map.invalidate()
        }

    var tool = DrawTool.NONE
        set(value) {
            field = value
            draft.clear()
            stroke.clear()
            gesture = Gesture.NONE
            if (value != DrawTool.NONE) select(null)
            listener.onDraftChanged()
            map.invalidate()
        }

    /** When on, a one finger drag draws a stroke for the line, arrow, and area tools. */
    var freehand = false
    /** Grid spacing in meters that new and moved points round to, or 0 for none. */
    var snapMeters = 0

    val draft = mutableListOf<Coordinate>()
    var selectedId: String? = null
        private set
    var selectedVertex: Int? = null
        private set

    val selected: MissionItem?
        get() = selectedId?.let { id ->
            missions.asSequence().filter(Mission::visible).flatMap { it.items }.firstOrNull { it.id == id }
        }

    private val stroke = mutableListOf<PointF>()
    private var editing: MissionItem? = null
    private var gesture = Gesture.NONE
    private var dragIndex = -1
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var multiTouch = false
    private var moved = false
    private var lastTapX = 0f
    private var lastTapY = 0f
    private var lastTapTime = 0L

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = 13.5f * density
    }
    private val dashes = DashPathEffect(floatArrayOf(9f * density, 6f * density), 0f)

    fun select(id: String?) {
        if (selectedId == id && selectedVertex == null) return
        selectedId = id
        selectedVertex = null
        editing = null
        listener.onSelectionChanged()
        map.invalidate()
    }

    /** Switches to a drawing tool with its first point already placed. */
    fun begin(tool: DrawTool, point: Coordinate) {
        this.tool = tool
        if (tool.kind != null) {
            draft += GridSnap.snap(point, snapMeters)
            listener.onDraftChanged()
            map.invalidate()
        }
    }

    fun undo() {
        if (draft.isNotEmpty()) {
            draft.removeAt(draft.lastIndex)
            listener.onDraftChanged()
            map.invalidate()
        }
    }

    /** Ends the shape in progress and reports it. Returns false when it has too few points. */
    fun finish(): Boolean {
        val kind = tool.kind ?: return false
        if (draft.size < kind.minimumPoints) {
            listener.onMessage("Add at least ${kind.minimumPoints} points first.")
            return false
        }
        val points = draft.toList()
        draft.clear()
        listener.onDraftChanged()
        map.invalidate()
        listener.onShapeFinished(kind, points)
        return true
    }

    /** Removes the highlighted point from the selected graphic, if enough points remain. */
    fun removeSelectedVertex() {
        val graphic = selected as? MissionGraphic ?: return
        val index = selectedVertex ?: return
        if (graphic.points.size <= graphic.kind.minimumPoints) {
            listener.onMessage("This shape needs at least ${graphic.kind.minimumPoints} points.")
            return
        }
        selectedVertex = null
        val edited = graphic.copy(points = graphic.points.filterIndexed { i, _ -> i != index })
        editing = edited
        listener.onItemEdited(edited)
        listener.onSelectionChanged()
    }

    // Drawing.

    override fun draw(canvas: Canvas, projection: Projection) {
        val rotation = map.mapOrientation
        val visible = missions.filter(Mission::visible).flatMap { it.items }
            .map { stored -> editing?.takeIf { it.id == stored.id } ?: stored }
        visible.filterIsInstance<MissionGraphic>().forEach {
            drawGraphic(canvas, projection, it, it.id == selectedId, rotation)
        }
        visible.filterIsInstance<MissionSymbol>().forEach {
            drawSymbol(canvas, projection, it, it.id == selectedId, rotation)
        }
        (visible.firstOrNull { it.id == selectedId } as? MissionGraphic)?.let { drawHandles(canvas, projection, it) }
        drawDraft(canvas, projection)
    }

    private fun project(projection: Projection, point: Coordinate): PointF {
        projection.toPixels(GeoPoint(point.lat, point.lon), reuse)
        return PointF(reuse.x.toFloat(), reuse.y.toFloat())
    }

    private fun onScreen(points: List<PointF>): Boolean {
        val margin = maxOf(map.width, map.height).toFloat()
        return points.any { it.x > -margin && it.x < map.width + margin && it.y > -margin && it.y < map.height + margin }
    }

    private fun drawGraphic(canvas: Canvas, projection: Projection, item: MissionGraphic, selected: Boolean, rotation: Float) {
        val points = item.points.map { project(projection, it) }
        if (points.isEmpty() || !onScreen(points)) return
        val sidc = item.sidc?.let(Sidc::parseOrNull)
        val measure = sidc?.let(ControlMeasures::find)
        val color = sidc?.let { ControlMeasures.color(it.affiliation.identity) } ?: INK
        val dashed = sidc?.anticipated == true
        val caption = measure?.caption(item.label, item.effectiveFrom, item.effectiveTo) ?: item.label
        when (item.kind) {
            GraphicKind.TEXT -> {
                if (selected) {
                    fill.color = SELECTION
                    canvas.drawCircle(points[0].x, points[0].y, 5f * density, fill)
                }
                drawCaption(canvas, caption.ifBlank { "Label" }, points[0].x, points[0].y, rotation, color, 15.5f)
            }
            GraphicKind.AREA -> {
                val path = pathOf(points, closed = true)
                fill.color = color and 0x00FFFFFF or 0x26000000
                canvas.drawPath(path, fill)
                strokePath(canvas, path, color, 3f, dashed, selected)
                if (caption.isNotBlank()) {
                    val cx = points.map { it.x }.average().toFloat()
                    val cy = points.map { it.y }.average().toFloat()
                    drawCaption(canvas, caption, cx, cy, rotation, color)
                }
            }
            GraphicKind.LINE, GraphicKind.FREEHAND -> {
                val path = pathOf(points, closed = false)
                strokePath(canvas, path, color, 3f, dashed, selected)
                if (measure?.style == MeasureStyle.FRONT_LINE) drawBumps(canvas, path, color)
                if (measure?.style == MeasureStyle.BOUNDARY) {
                    drawBoundaryMarks(canvas, path, sidc.echelon?.let(GraphicLayout::echelonMark).orEmpty(),
                        item.label, item.otherLabel, rotation, color)
                } else if (caption.isNotBlank()) {
                    val first = points.first()
                    val last = points.last()
                    drawCaption(canvas, caption, first.x, first.y - 12f * density, rotation, color, above = true)
                    if (hypot(last.x - first.x, last.y - first.y) > 140f * density) {
                        drawCaption(canvas, caption, last.x, last.y - 12f * density, rotation, color, above = true)
                    }
                }
            }
            GraphicKind.ARROW -> {
                val anchor = item.points.last()
                val metersPerPixel = TileSystem.GroundResolution(anchor.lat, projection.zoomLevel)
                drawArrow(canvas, points, color, dashed, selected, measure?.style ?: MeasureStyle.PLAIN,
                    GraphicLayout.axisWidth(item.widthMeters, metersPerPixel * density))
                if (caption.isNotBlank()) {
                    val middle = points[(points.size - 1) / 2]
                    drawCaption(canvas, caption, middle.x, middle.y - 16f * density, rotation, color)
                }
            }
        }
    }

    private fun pathOf(points: List<PointF>, closed: Boolean) = Path().apply {
        points.forEachIndexed { index, point -> if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y) }
        if (closed) close()
    }

    /**
     * A boundary carries its size mark across the line, turned to follow it,
     * with the unit on each side named beside it.
     */
    private fun drawBoundaryMarks(canvas: Canvas, path: Path, mark: String, near: String, far: String,
                                  rotation: Float, color: Int) {
        if (mark.isEmpty() && near.isBlank() && far.isBlank()) return
        val measure = PathMeasure(path, false)
        val position = FloatArray(2)
        val tangent = FloatArray(2)
        for (station in GraphicLayout.boundaryStations(measure.length / density)) {
            if (!measure.getPosTan(measure.length * station, position, tangent)) continue
            val x = position[0]
            val y = position[1]
            if (mark.isNotEmpty()) {
                var angle = Math.toDegrees(atan2(tangent[1], tangent[0]).toDouble()).toFloat()
                if (angle > 90f) angle -= 180f else if (angle < -90f) angle += 180f
                canvas.save()
                canvas.rotate(angle, x, y)
                drawCaption(canvas, mark, x, y, 0f, color, 15f)
                canvas.restore()
            }
            // Names are drawn upright, so the line's normal is turned into their frame to size the gap.
            val turn = Math.toRadians(rotation.toDouble())
            val nx = (tangent[1] * cos(turn) + tangent[0] * sin(turn)).toFloat()
            val ny = (tangent[1] * sin(turn) - tangent[0] * cos(turn)).toFloat()
            text.textSize = 13.5f * density
            fun side(name: String, sign: Float) {
                if (name.isBlank()) return
                val reach = GraphicLayout.sideReach(nx, ny, text.measureText(name.trim()), text.textSize)
                drawCaption(canvas, name.trim(), x + sign * tangent[1] * reach, y - sign * tangent[0] * reach, rotation, color)
            }
            side(near, 1f)
            side(far, -1f)
        }
    }

    /** Strokes with a light casing so graphics stay readable on any basemap. */
    private fun strokePath(canvas: Canvas, path: Path, color: Int, widthDp: Float, dashed: Boolean, selected: Boolean) {
        line.pathEffect = null
        if (selected) {
            line.color = SELECTION
            line.strokeWidth = (widthDp + 7f) * density
            canvas.drawPath(path, line)
        }
        line.color = CASING
        line.strokeWidth = (widthDp + 2.5f) * density
        canvas.drawPath(path, line)
        line.color = color
        line.strokeWidth = widthDp * density
        line.pathEffect = if (dashed) dashes else null
        canvas.drawPath(path, line)
        line.pathEffect = null
    }

    /** The half circles along a front line trace. */
    private fun drawBumps(canvas: Canvas, path: Path, color: Int) {
        val measure = PathMeasure(path, false)
        val radius = 7f * density
        val position = FloatArray(2)
        val tangent = FloatArray(2)
        val arc = RectF(-radius, -radius, radius, radius)
        line.color = color
        line.strokeWidth = 2.5f * density
        var distance = radius
        while (distance < measure.length) {
            if (measure.getPosTan(distance, position, tangent)) {
                canvas.save()
                canvas.translate(position[0], position[1])
                canvas.rotate(Math.toDegrees(atan2(tangent[1], tangent[0]).toDouble()).toFloat())
                canvas.drawArc(arc, 180f, 180f, false, line)
                canvas.restore()
            }
            distance += radius * 2
        }
    }

    private fun drawArrow(canvas: Canvas, points: List<PointF>, color: Int, dashed: Boolean, selected: Boolean,
                          style: MeasureStyle, axisWidth: Float) {
        if (points.size < 2) return
        val tip = points.last()
        val before = points.dropLast(1).lastOrNull { hypot(tip.x - it.x, tip.y - it.y) > 1f } ?: return
        val angle = atan2(tip.y - before.y, tip.x - before.x)
        val wide = style.wide
        // The head of an axis of advance grows with its shaft.
        val scale = axisWidth / GraphicLayout.DEFAULT_AXIS_WIDTH
        val headLength = (if (wide) GraphicLayout.HEAD_LENGTH * scale else 17f) * density
        val headHalf = (if (wide) GraphicLayout.HEAD_HALF * scale else 8.5f) * density
        fun head(at: PointF) = Path().apply {
            val backX = at.x - cos(angle) * headLength
            val backY = at.y - sin(angle) * headLength
            moveTo(at.x, at.y)
            lineTo(backX - sin(angle) * headHalf, backY + cos(angle) * headHalf)
            lineTo(backX + sin(angle) * headHalf, backY - cos(angle) * headHalf)
            close()
        }
        // The shaft stops at the base of the head so the tip stays sharp.
        val segment = hypot(tip.x - before.x, tip.y - before.y)
        val shaftEnd = if (segment > headLength) {
            PointF(tip.x - cos(angle) * headLength * 0.85f, tip.y - sin(angle) * headLength * 0.85f)
        } else tip
        val shaft = pathOf(points.dropLast(1) + shaftEnd, closed = false)
        if (wide) {
            line.pathEffect = null
            if (selected) {
                line.color = SELECTION
                line.strokeWidth = (axisWidth + 7f) * density
                canvas.drawPath(shaft, line)
            }
            line.color = color
            line.strokeWidth = axisWidth * density
            line.pathEffect = if (dashed) dashes else null
            canvas.drawPath(shaft, line)
            line.pathEffect = null
            line.color = CASING
            line.strokeWidth = (axisWidth - 6f) * density
            canvas.drawPath(shaft, line)
            val outline = head(tip)
            fill.color = CASING
            canvas.drawPath(outline, fill)
            line.color = color
            line.strokeWidth = 3f * density
            canvas.drawPath(outline, line)
            if (style == MeasureStyle.WIDE_MAIN_ARROW) {
                // The two sides of the shaft meet at a point inside the head.
                val baseX = tip.x - cos(angle) * headLength
                val baseY = tip.y - sin(angle) * headLength
                val neck = (axisWidth / 2f - 1.5f) * density
                val reach = headLength * GraphicLayout.MAIN_NOTCH
                canvas.drawPath(Path().apply {
                    moveTo(baseX - sin(angle) * neck, baseY + cos(angle) * neck)
                    lineTo(baseX + cos(angle) * reach, baseY + sin(angle) * reach)
                    lineTo(baseX + sin(angle) * neck, baseY - cos(angle) * neck)
                }, line)
            }
        } else {
            strokePath(canvas, shaft, color, 3f, dashed, selected)
            fill.color = color
            canvas.drawPath(head(tip), fill)
            if (style == MeasureStyle.MAIN_ARROW) {
                val second = PointF(tip.x - cos(angle) * 10f * density, tip.y - sin(angle) * 10f * density)
                canvas.drawPath(head(second), fill)
            }
        }
    }

    /**
     * Text stays upright when the map is rotated. A caption of several lines
     * is centered on [y], or with [above] ends there so it grows away from a line.
     */
    private fun drawCaption(canvas: Canvas, value: String, x: Float, y: Float, rotation: Float, color: Int,
                            sizeDp: Float = 13.5f, above: Boolean = false) {
        canvas.save()
        canvas.rotate(-rotation, x, y)
        text.textSize = sizeDp * density
        val lines = value.split('\n')
        val pitch = text.textSize * 1.2f
        val first = y + text.textSize * 0.35f - pitch * (lines.size - 1) * (if (above) 1f else 0.5f)
        lines.forEachIndexed { index, part ->
            val baseline = first + pitch * index
            text.style = Paint.Style.STROKE
            text.strokeWidth = 3.5f * density
            text.color = CASING
            canvas.drawText(part, x, baseline, text)
            text.style = Paint.Style.FILL
            text.color = color
            canvas.drawText(part, x, baseline, text)
        }
        canvas.restore()
    }

    private fun painterFor(symbol: MissionSymbol): SymbolPainter {
        val labels = symbol.labels
        val key = SymbolKey(symbol.sidc, labels)
        painters[key]?.let { return it }
        if (painters.size > 300) painters.clear()
        val drawing = Sidc.parseOrNull(symbol.sidc)?.let { runCatching { SymbolRenderer.render(it, labels) }.getOrNull() }
            ?: SymbolRenderer.render(Sidc.parse("SUGP------"), labels)
        return SymbolPainter(drawing).also { painters[key] = it }
    }

    /** The middle of a symbol's frame on screen, which differs from its anchor for headquarters. */
    private fun symbolCenter(projection: Projection, symbol: MissionSymbol): PointF {
        val anchor = project(projection, symbol.point)
        val drawing = painterFor(symbol).drawing
        val frame = drawing.frame
        return PointF(anchor.x + ((frame.left + frame.right) / 2f - drawing.anchorX) * symbolScale,
            anchor.y + ((frame.top + frame.bottom) / 2f - drawing.anchorY) * symbolScale)
    }

    private fun drawSymbol(canvas: Canvas, projection: Projection, symbol: MissionSymbol, selected: Boolean, rotation: Float) {
        val anchor = project(projection, symbol.point)
        if (!onScreen(listOf(anchor))) return
        canvas.save()
        canvas.rotate(-rotation, anchor.x, anchor.y)
        if (selected) {
            val center = symbolCenter(projection, symbol)
            line.pathEffect = null
            line.color = SELECTION
            line.strokeWidth = 3.5f * density
            canvas.drawCircle(center.x, center.y, 116f * symbolScale, line)
        }
        painterFor(symbol).draw(canvas, anchor.x, anchor.y, symbolScale)
        canvas.restore()
    }

    private fun showsHandles(graphic: MissionGraphic) = graphic.kind != GraphicKind.TEXT && graphic.points.size <= 80

    private fun drawHandles(canvas: Canvas, projection: Projection, graphic: MissionGraphic) {
        if (!showsHandles(graphic)) return
        val points = graphic.points.map { project(projection, it) }
        line.pathEffect = null
        if (points.size <= 30) {
            midpoints(points, graphic.kind == GraphicKind.AREA).forEach { middle ->
                fill.color = 0xB3FFFFFF.toInt()
                canvas.drawCircle(middle.x, middle.y, 5f * density, fill)
                line.color = INK
                line.strokeWidth = 1.2f * density
                canvas.drawCircle(middle.x, middle.y, 5f * density, line)
            }
        }
        points.forEachIndexed { index, point ->
            fill.color = if (index == selectedVertex) SELECTION else 0xFFFFFFFF.toInt()
            canvas.drawCircle(point.x, point.y, 8f * density, fill)
            line.color = INK
            line.strokeWidth = 2f * density
            canvas.drawCircle(point.x, point.y, 8f * density, line)
        }
    }

    private fun midpoints(points: List<PointF>, closed: Boolean): List<PointF> {
        val pairs = points.zipWithNext() + if (closed && points.size > 2) listOf(points.last() to points.first()) else emptyList()
        return pairs.map { (a, b) -> PointF((a.x + b.x) / 2f, (a.y + b.y) / 2f) }
    }

    private fun drawDraft(canvas: Canvas, projection: Projection) {
        if (stroke.size > 1) {
            strokePath(canvas, pathOf(stroke, closed = false), DRAFT, 3f, dashed = false, selected = false)
        }
        if (draft.isEmpty()) return
        val points = draft.map { project(projection, it) }
        if (points.size > 1) {
            val path = pathOf(points, closed = false)
            line.pathEffect = null
            line.color = INK
            line.strokeWidth = 5.5f * density
            canvas.drawPath(path, line)
            line.color = DRAFT
            line.strokeWidth = 3f * density
            line.pathEffect = dashes
            canvas.drawPath(path, line)
            if (tool == DrawTool.AREA && points.size > 2) {
                line.strokeWidth = 1.5f * density
                canvas.drawLine(points.last().x, points.last().y, points.first().x, points.first().y, line)
            }
            line.pathEffect = null
        }
        points.forEachIndexed { index, point ->
            val radius = (if (index == points.lastIndex) 8f else 5f) * density
            fill.color = DRAFT
            canvas.drawCircle(point.x, point.y, radius, fill)
            line.color = INK
            line.strokeWidth = 2f * density
            canvas.drawCircle(point.x, point.y, radius, line)
        }
    }

    // Touch handling.

    private fun coordinate(projection: Projection, x: Float, y: Float, snap: Boolean = true): Coordinate {
        val geo = projection.fromPixels(x.toInt(), y.toInt())
        val point = Coordinate(geo.latitude.coerceIn(-90.0, 90.0), geo.longitude.coerceIn(-180.0, 180.0))
        return if (snap) GridSnap.snap(point, snapMeters) else point
    }

    private fun near(a: PointF, x: Float, y: Float, reach: Float = handleReach) = hypot(a.x - x, a.y - y) <= reach

    private fun tick() = map.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

    override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
        val projection = mapView.projection
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downTime = SystemClock.uptimeMillis()
                multiTouch = false
                moved = false
                gesture = Gesture.NONE
                dragIndex = -1
                if (tool.kind != null) {
                    // A second tap in the same place ends the shape.
                    if (!freehand && draft.isNotEmpty() && downTime - lastTapTime < 320 &&
                        hypot(event.x - lastTapX, event.y - lastTapY) < slop * 1.5f
                    ) {
                        gesture = Gesture.SWALLOW
                        lastTapTime = 0
                        finish()
                        return true
                    }
                    if (freehand) {
                        gesture = Gesture.STROKE
                        stroke.clear()
                        stroke += PointF(event.x, event.y)
                        return true
                    }
                    if (draft.isNotEmpty() && near(project(projection, draft.last()), event.x, event.y)) {
                        gesture = Gesture.DRAG_DRAFT
                        return true
                    }
                } else if (tool == DrawTool.NONE) {
                    when (val item = selected) {
                        is MissionGraphic -> if (item.kind == GraphicKind.TEXT) {
                            if (near(project(projection, item.points[0]), event.x, event.y, 30f * density)) {
                                gesture = Gesture.DRAG_ITEM
                                return true
                            }
                        } else if (showsHandles(item)) {
                            val points = item.points.map { project(projection, it) }
                            val vertex = points.indices.minByOrNull { hypot(points[it].x - event.x, points[it].y - event.y) }
                            if (vertex != null && near(points[vertex], event.x, event.y)) {
                                gesture = Gesture.DRAG_VERTEX
                                dragIndex = vertex
                                return true
                            }
                            if (points.size <= 30) {
                                val middles = midpoints(points, item.kind == GraphicKind.AREA)
                                val middle = middles.indices.minByOrNull { hypot(middles[it].x - event.x, middles[it].y - event.y) }
                                if (middle != null && near(middles[middle], event.x, event.y, 18f * density)) {
                                    // Dragging a midpoint inserts a new point there.
                                    val inserted = item.points.toMutableList().apply {
                                        add(middle + 1, coordinate(projection, middles[middle].x, middles[middle].y, snap = false))
                                    }
                                    editing = item.copy(points = inserted)
                                    gesture = Gesture.DRAG_VERTEX
                                    dragIndex = middle + 1
                                    moved = true
                                    return true
                                }
                            }
                        }
                        is MissionSymbol -> if (near(symbolCenter(projection, item), event.x, event.y, 30f * density)) {
                            gesture = Gesture.DRAG_ITEM
                            return true
                        }
                        null -> Unit
                    }
                }
                return false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger always hands the gesture back to the map.
                multiTouch = true
                if (gesture != Gesture.NONE && gesture != Gesture.SWALLOW) {
                    stroke.clear()
                    editing = null
                    gesture = Gesture.NONE
                    mapView.invalidate()
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(event.x - downX, event.y - downY) > slop) moved = true
                when (gesture) {
                    Gesture.DRAG_DRAFT -> if (moved) {
                        draft[draft.lastIndex] = coordinate(projection, event.x, event.y)
                        mapView.invalidate()
                    }
                    Gesture.STROKE -> {
                        val last = stroke.last()
                        if (hypot(event.x - last.x, event.y - last.y) > 5f * density) {
                            stroke += PointF(event.x, event.y)
                            mapView.invalidate()
                        }
                    }
                    Gesture.DRAG_VERTEX -> if (moved) {
                        val graphic = (editing ?: selected) as? MissionGraphic
                        if (graphic != null && dragIndex in graphic.points.indices) {
                            editing = graphic.copy(points = graphic.points.toMutableList().apply {
                                set(dragIndex, coordinate(projection, event.x, event.y))
                            })
                            mapView.invalidate()
                        }
                    }
                    Gesture.DRAG_ITEM -> if (moved) {
                        val point = when (val item = editing ?: selected) {
                            is MissionSymbol -> {
                                // Keep the finger on the frame while the anchor follows.
                                val center = symbolCenter(projection, item)
                                val anchor = project(projection, item.point)
                                coordinate(projection, event.x - (center.x - anchor.x), event.y - (center.y - anchor.y))
                            }
                            else -> coordinate(projection, event.x, event.y)
                        }
                        editing = when (val item = editing ?: selected) {
                            is MissionSymbol -> item.copy(point = point)
                            is MissionGraphic -> item.copy(points = listOf(point))
                            null -> null
                        }
                        mapView.invalidate()
                    }
                    Gesture.SWALLOW -> Unit
                    Gesture.NONE -> return false
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val finished = gesture
                gesture = Gesture.NONE
                when (finished) {
                    Gesture.DRAG_DRAFT -> {
                        if (moved) {
                            tick()
                            listener.onDraftChanged()
                        } else rememberTap(event)
                        return true
                    }
                    Gesture.STROKE -> {
                        finishStroke(projection)
                        return true
                    }
                    Gesture.DRAG_VERTEX -> {
                        val edited = editing
                        if (moved && edited != null) {
                            tick()
                            listener.onItemEdited(edited)
                        } else {
                            // A tap on a handle highlights it so it can be removed.
                            editing = null
                            selectedVertex = if (selectedVertex == dragIndex) null else dragIndex
                            listener.onSelectionChanged()
                            mapView.invalidate()
                        }
                        return true
                    }
                    Gesture.DRAG_ITEM -> {
                        val edited = editing
                        if (moved && edited != null) {
                            tick()
                            listener.onItemEdited(edited)
                        } else editing = null
                        return true
                    }
                    Gesture.SWALLOW -> return true
                    Gesture.NONE -> {
                        val tap = !multiTouch && !moved && SystemClock.uptimeMillis() - downTime < 450
                        if (tap && tool != DrawTool.NONE) placeTap(projection, event)
                        return false
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                stroke.clear()
                editing = null
                gesture = Gesture.NONE
                mapView.invalidate()
                return false
            }
        }
        return false
    }

    private fun rememberTap(event: MotionEvent) {
        lastTapX = event.x
        lastTapY = event.y
        lastTapTime = SystemClock.uptimeMillis()
    }

    private fun placeTap(projection: Projection, event: MotionEvent) {
        val point = coordinate(projection, event.x, event.y)
        if (tool.kind != null) {
            if (freehand) return
            draft += point
            rememberTap(event)
            tick()
            listener.onDraftChanged()
            map.invalidate()
        } else {
            tick()
            listener.onPlace(tool, point)
        }
    }

    private fun finishStroke(projection: Projection) {
        val kind = tool.kind
        val drawn = stroke.toList()
        stroke.clear()
        map.invalidate()
        if (kind == null || drawn.size < 2) return
        val kept = PathSimplifier.keep(drawn.map { it.x to it.y }, 2.5f * density).map { drawn[it] }
        val points = kept.map { coordinate(projection, it.x, it.y, snap = false) }
        if (points.size < kind.minimumPoints) {
            listener.onMessage("Draw a longer stroke.")
            return
        }
        tick()
        listener.onShapeFinished(if (kind == GraphicKind.LINE) GraphicKind.FREEHAND else kind, points)
    }

    private fun hit(projection: Projection, x: Float, y: Float): MissionItem? {
        val items = missions.filter(Mission::visible).flatMap { it.items }.asReversed()
        items.filterIsInstance<MissionSymbol>().firstOrNull { near(symbolCenter(projection, it), x, y, 28f * density) }
            ?.let { return it }
        val reach = 18f * density
        return items.filterIsInstance<MissionGraphic>().firstOrNull { graphic ->
            val points = graphic.points.map { project(projection, it) }
            if (graphic.kind == GraphicKind.TEXT) return@firstOrNull near(points[0], x, y, 28f * density)
            val segments = points.zipWithNext() +
                if (graphic.kind == GraphicKind.AREA) listOf(points.last() to points.first()) else emptyList()
            segments.any { (a, b) -> PathSimplifier.distance(x to y, a.x to a.y, b.x to b.y) <= reach }
        }
    }

    // While a tool is active, taps belong to the diagram and not to the layers below.

    override fun onSingleTapConfirmed(event: MotionEvent, mapView: MapView): Boolean {
        if (tool != DrawTool.NONE) return true
        val found = hit(mapView.projection, event.x, event.y)
        if (found == null && selectedId == null) return false
        if (found != null) tick()
        select(found?.id)
        return found != null
    }

    override fun onDoubleTap(event: MotionEvent, mapView: MapView) = tool != DrawTool.NONE

    override fun onLongPress(event: MotionEvent, mapView: MapView) = tool != DrawTool.NONE || selectedId != null

    companion object {
        const val INK = 0xFF16181B.toInt()
        const val CASING = 0xF2FFFFFF.toInt()
        const val DRAFT = 0xFFCCF584.toInt()
        const val SELECTION = 0xFFFFB020.toInt()
    }
}
