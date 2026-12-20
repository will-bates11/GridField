package org.gridfield.app.symbology

/** The text modifiers shown around a symbol. Field letters are the standard's. */
data class SymbolLabels(
    /** Field T, unique designation, at the lower left. */
    val designation: String = "",
    /** Field M, higher formation, at the lower right. */
    val higherFormation: String = "",
    /** Field C, quantity of equipment, above the frame. */
    val quantity: String = "",
    /** Field H, additional information, at the right. */
    val additionalInfo: String = ""
)

/**
 * Turns a symbol code into vector elements: frame, fill, function icon, and
 * the modifiers for size, headquarters, task force, feint or dummy, mobility,
 * status, and text fields.
 */
object SymbolRenderer {

    private const val BLACK = SymbolDrawing.BLACK
    private const val LABEL_SIZE = 28f
    private const val CAPABLE = 0xFF00C000.toInt()
    private const val AT_CAPACITY = 0xFF4060FF.toInt()
    private val NUMBERED_INSIDE = setOf("GGPPC--", "GGPPD--")


    fun render(sidc: Sidc, labels: SymbolLabels = SymbolLabels()): SymbolDrawing {
        if (sidc.isTacticalGraphic) {
            val measure = ControlMeasures.find(sidc)
            require(measure == null || measure.geometry == MeasureGeometry.POINT) {
                "Line and area graphics are drawn as map geometry, not as point symbols."
            }
            return controlPoint(sidc, measure, labels)
        }
        val frame = Frame.of(sidc)
        val match = SymbolCatalog.find(sidc)
        val elements = mutableListOf<Element>()
        val uncertain = sidc.affiliation.uncertain || sidc.anticipated

        elements += Element.Shape(frame.area, fill = frame.fill)
        if (sidc.isWarfighting && sidc.dimension == Dimension.SPACE) {
            elements += Element.Shape(Frame.spaceCap(frame.identity), fill = BLACK)
        }
        elements += Element.Shape(frame.outline, stroke = BLACK, dashed = uncertain)
        match?.let { elements += IconBuilder(frame).apply(it.def.icon).elements }

        val box = frame.box
        var top = box.top
        if (sidc.installation) {
            elements += Element.Shape(path { rect(85f, box.top - 12f, 115f, box.top) }, fill = BLACK, stroke = BLACK)
            top = box.top - 12f
        }
        sidc.echelon?.let { echelon ->
            elements += echelonMarks(echelon, top - 6f)
            top -= 32f
        }
        if (sidc.taskForce) {
            val half = taskForceHalfWidth(sidc.echelon)
            val roof = if (sidc.echelon == null) box.top - 34f else top - 4f
            elements += Element.Shape(path {
                polyline(100f - half, box.top, 100f - half, roof, 100f + half, roof, 100f + half, box.top)
            }, stroke = BLACK)
            top = roof
        }
        if (sidc.feintDummy) {
            val peak = top - 28f
            elements += Element.Shape(path { polyline(box.left, box.top, 100f, peak, box.right, box.top) },
                stroke = BLACK, dashed = true)
            top = peak
        }

        var anchorX = 100f
        var anchorY = 100f
        if (sidc.headquarters) {
            // The staff starts where the frame's left edge meets its base and
            // its free end marks the headquarters location.
            val startY = if (frame.shape == FrameShape.RECTANGLE || frame.shape == FrameShape.SQUARE) box.bottom else 100f
            val endY = box.bottom + 60f
            elements += Element.Shape(path { move(box.left, startY); line(box.left, endY) }, stroke = BLACK)
            anchorX = box.left
            anchorY = endY
        }

        when (sidc.status) {
            Status.DAMAGED -> elements += Element.Shape(
                path { move(box.left - 8f, box.bottom + 8f); line(box.right + 8f, box.top - 8f) },
                stroke = BLACK, strokeWidth = 6f
            )
            Status.DESTROYED -> elements += Element.Shape(path {
                move(box.left - 8f, box.bottom + 8f); line(box.right + 8f, box.top - 8f)
                move(box.left - 8f, box.top - 8f); line(box.right + 8f, box.bottom + 8f)
            }, stroke = BLACK, strokeWidth = 6f)
            else -> Unit
        }

        var below = box.bottom
        sidc.mobility?.let { mobility ->
            elements += mobilityMarks(mobility, below + 8f)
            below += 32f
        }
        // Fully capable and full to capacity have no mark of their own. The standard's
        // alternative display for condition is a colored bar under the frame.
        val condition = when (sidc.status) {
            Status.FULLY_CAPABLE -> CAPABLE
            Status.FULL_TO_CAPACITY -> AT_CAPACITY
            else -> null
        }
        condition?.let {
            elements += Element.Shape(path { rect(box.left, below + 6f, box.right, below + 18f) },
                fill = it, stroke = BLACK, strokeWidth = 2f)
        }

        // Exercise tracks carry a letter beside the frame: J and K for joker
        // and faker, X for the other exercise identities.
        val marker = when (sidc.affiliation) {
            Affiliation.JOKER -> "J"
            Affiliation.FAKER -> "K"
            else -> if (sidc.affiliation.exercise) "X" else null
        }
        marker?.let {
            elements += Element.Label(it, box.right + 8f, box.top + 10f, LABEL_SIZE, TextAnchor.START)
        }

        if (labels.quantity.isNotBlank()) {
            elements += Element.Label(labels.quantity.trim(), 100f, top - 8f, LABEL_SIZE)
        }
        if (labels.designation.isNotBlank()) {
            elements += Element.Label(labels.designation.trim(), box.left - 8f, box.bottom, LABEL_SIZE, TextAnchor.END)
        }
        if (labels.higherFormation.isNotBlank()) {
            elements += Element.Label(labels.higherFormation.trim(), box.right + 8f, box.bottom, LABEL_SIZE,
                TextAnchor.START)
        }
        if (labels.additionalInfo.isNotBlank()) {
            elements += Element.Label(labels.additionalInfo.trim(), box.right + 8f, 108f, LABEL_SIZE, TextAnchor.START)
        }

        return SymbolDrawing(
            elements = elements,
            bounds = checkNotNull(SymbolDrawing.boundsOf(elements)),
            anchorX = anchorX,
            anchorY = anchorY,
            frame = box,
            recognized = match?.exact == true,
            name = match?.def?.name ?: "Unlisted symbol"
        )
    }

    /**
     * Most control points are a box holding the abbreviation, with a tip that
     * sits on the location. A contact point is the same box holding its number.
     * A coordination point is a crossed circle, a decision point is a star
     * holding its number, and a point target is a cross.
     */
    private fun controlPoint(sidc: Sidc, measure: ControlMeasure?, labels: SymbolLabels): SymbolDrawing {
        val color = ControlMeasures.color(sidc.affiliation.identity)
        val elements = mutableListOf<Element>()
        val frame: Bounds
        val anchorY: Float
        if (measure?.key == "FPTS---") {
            elements += Element.Shape(path {
                move(100f, 60f); line(100f, 140f)
                move(60f, 100f); line(140f, 100f)
            }, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
            frame = Bounds(60f, 60f, 140f, 140f)
            anchorY = 100f
        } else if (measure?.key == "GGPPO--") {
            val ring = path { circle(100f, 100f, 42f) }
            elements += Element.Shape(ring, fill = SymbolDrawing.WHITE)
            elements += Element.Shape(ring, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
            elements += Element.Shape(path {
                move(70.3f, 70.3f); line(129.7f, 129.7f)
                move(129.7f, 70.3f); line(70.3f, 129.7f)
            }, stroke = color, strokeWidth = 5f)
            frame = Bounds(58f, 58f, 142f, 142f)
            anchorY = 100f
        } else if (measure?.key == "GGPPD--") {
            val star = path {
                // Five points on a 60 unit circle, joined through an inner ring of 26.
                polyline(100f, 40f, 115.3f, 79f, 157.1f, 81.5f, 124.7f, 108f, 135.3f, 148.5f,
                    100f, 126f, 64.7f, 148.5f, 75.3f, 108f, 42.9f, 81.5f, 84.7f, 79f).close()
            }
            elements += Element.Shape(star, fill = SymbolDrawing.WHITE)
            elements += Element.Shape(star, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
            inside(labels.designation, 110f)?.let { elements += it.copy(color = color) }
            frame = Bounds(42f, 40f, 158f, 149f)
            anchorY = 100f
        } else if (measure?.key == "GGPPC--") {
            val outline = path { polyline(55f, 40f, 145f, 40f, 145f, 105f, 100f, 160f, 55f, 105f).close() }
            elements += Element.Shape(outline, fill = SymbolDrawing.WHITE)
            elements += Element.Shape(outline, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
            inside(labels.designation, 86f)?.let { elements += it.copy(color = color) }
            frame = Bounds(55f, 40f, 145f, 160f)
            anchorY = 160f
        } else {
            val outline = path { polyline(55f, 40f, 145f, 40f, 145f, 105f, 100f, 160f, 55f, 105f).close() }
            elements += Element.Shape(outline, fill = SymbolDrawing.WHITE)
            elements += Element.Shape(outline, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
            val text = measure?.abbreviation.orEmpty()
            val size = if (text.length <= 2) 38f else 30f
            elements += Element.Label(text, 100f, 72f + size * 0.35f, size, color = color)
            frame = Bounds(55f, 40f, 145f, 160f)
            anchorY = 160f
        }
        if (labels.designation.isNotBlank() && measure?.key !in NUMBERED_INSIDE) {
            elements += Element.Label(labels.designation.trim(), frame.right + 8f, 82f, LABEL_SIZE, TextAnchor.START)
        }
        return SymbolDrawing(elements, checkNotNull(SymbolDrawing.boundsOf(elements)), 100f, anchorY, frame,
            recognized = measure != null, name = measure?.name ?: "Unlisted control point")
    }

    /** A point's number or name, sized to stay inside its marker. */
    private fun inside(text: String, baseline: Float): Element.Label? {
        val value = text.trim().take(4)
        if (value.isEmpty()) return null
        return Element.Label(value, 100f, baseline, if (value.length <= 2) 34f else 20f)
    }

    /** Mobility marks sit under the frame with their top at [top]. */
    private fun mobilityMarks(mobility: Mobility, top: Float): List<Element> {
        val left = 55f
        val right = 145f
        val out = mutableListOf<Element>()
        fun stroke(block: PathBuilder.() -> Unit) { out += Element.Shape(path(block), stroke = BLACK) }
        fun wheel(x: Float, y: Float = top + 10f, r: Float = 7f) = stroke { circle(x, y, r) }
        fun track(from: Float) = stroke {
            move(from + 8f, top); line(right - 8f, top)
            cubic(right + 3f, top, right + 3f, top + 16f, right - 8f, top + 16f)
            line(from + 8f, top + 16f)
            cubic(from - 3f, top + 16f, from - 3f, top, from + 8f, top)
            close()
        }
        fun runner(curlLeft: Boolean, curlRight: Boolean) = stroke {
            val base = top + 14f
            if (curlLeft) { move(left, top); cubic(left, base, left + 4f, base, left + 14f, base) } else move(left, base)
            if (curlRight) { line(right - 14f, base); cubic(right - 4f, base, right, base, right, top) } else line(right, base)
        }
        fun box(x: Float) = stroke { rect(x - 6f, top + 2f, x + 6f, top + 14f) }
        when (mobility) {
            Mobility.WHEELED -> {
                stroke { move(left, top); line(right, top) }
                wheel(left + 9f); wheel(right - 9f)
            }
            Mobility.CROSS_COUNTRY -> {
                stroke { move(left, top); line(right, top) }
                wheel(left + 9f); wheel(100f); wheel(right - 9f)
            }
            Mobility.TRACKED -> track(left)
            Mobility.WHEELED_AND_TRACKED -> {
                wheel(left + 8f, top + 8f, 8f)
                track(left + 24f)
            }
            Mobility.TOWED -> {
                stroke { move(left + 14f, top + 8f); line(right - 14f, top + 8f) }
                wheel(left + 7f, top + 8f); wheel(right - 7f, top + 8f)
            }
            Mobility.RAIL -> {
                stroke { move(left, top); line(right, top) }
                listOf(left + 8f, left + 24f, right - 24f, right - 8f).forEach { wheel(it) }
            }
            Mobility.OVER_SNOW -> runner(curlLeft = true, curlRight = false)
            Mobility.SLED -> runner(curlLeft = true, curlRight = true)
            Mobility.PACK_ANIMALS -> stroke {
                polyline(left + 15f, top + 18f, left + 30f, top, 100f, top + 18f, right - 30f, top, right - 15f, top + 18f)
            }
            Mobility.BARGE -> stroke {
                move(left, top); cubic(left + 15f, top + 22f, right - 15f, top + 22f, right, top)
            }
            Mobility.AMPHIBIOUS -> stroke {
                val step = (right - left) / 6f
                move(left, top + 8f)
                repeat(6) { index ->
                    val x = left + index * step
                    val bend = if (index % 2 == 0) top - 4f else top + 20f
                    cubic(x + step * 0.25f, bend, x + step * 0.75f, bend, x + step, top + 8f)
                }
            }
            Mobility.TOWED_ARRAY_SHORT -> {
                stroke { move(left + 12f, top + 8f); line(right - 12f, top + 8f) }
                box(left + 6f); box(right - 6f)
            }
            Mobility.TOWED_ARRAY_LONG -> {
                stroke { move(left + 12f, top + 8f); line(right - 12f, top + 8f) }
                listOf(left + 6f, left + 34f, right - 34f, right - 6f).forEach { box(it) }
            }
        }
        return out
    }

    private fun taskForceHalfWidth(echelon: Echelon?) = maxOf(45f, (echelonWidth(echelon) / 2f) + 10f)

    private fun echelonWidth(echelon: Echelon?): Float = when (echelon) {
        null -> 0f
        Echelon.TEAM -> 30f
        Echelon.SQUAD, Echelon.SECTION, Echelon.PLATOON -> (echelon.ordinal) * 22f
        Echelon.COMPANY, Echelon.BATTALION, Echelon.REGIMENT -> (echelon.ordinal - 3) * 14f
        Echelon.COMMAND -> 56f
        else -> (echelon.ordinal - Echelon.BRIGADE.ordinal + 1) * 26f
    }

    /** Size marks sit above the frame with their base at [base]. */
    private fun echelonMarks(echelon: Echelon, base: Float): List<Element> {
        val out = mutableListOf<Element>()
        fun spread(count: Int, pitch: Float, draw: (Float) -> Unit) {
            val start = 100f - (count - 1) * pitch / 2f
            repeat(count) { draw(start + it * pitch) }
        }
        when (echelon) {
            Echelon.TEAM -> {
                out += Element.Shape(path { circle(100f, base - 12f, 11f) }, stroke = BLACK)
                out += Element.Shape(path { move(89f, base - 1f); line(111f, base - 23f) }, stroke = BLACK)
            }
            Echelon.SQUAD, Echelon.SECTION, Echelon.PLATOON ->
                spread(echelon.ordinal, 22f) { x ->
                    out += Element.Shape(path { circle(x, base - 9f, 7.5f) }, fill = BLACK)
                }
            Echelon.COMPANY, Echelon.BATTALION, Echelon.REGIMENT ->
                spread(echelon.ordinal - 3, 14f) { x ->
                    out += Element.Shape(path { move(x, base); line(x, base - 24f) }, stroke = BLACK, strokeWidth = 5f)
                }
            Echelon.COMMAND -> spread(2, 28f) { x ->
                out += Element.Shape(path {
                    move(x - 10f, base - 12f); line(x + 10f, base - 12f)
                    move(x, base - 22f); line(x, base - 2f)
                }, stroke = BLACK)
            }
            else -> spread(echelon.ordinal - Echelon.BRIGADE.ordinal + 1, 26f) { x ->
                out += Element.Shape(path {
                    move(x - 10f, base - 22f); line(x + 10f, base - 2f)
                    move(x - 10f, base - 2f); line(x + 10f, base - 22f)
                }, stroke = BLACK)
            }
        }
        return out
    }
}
