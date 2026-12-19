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
 * the modifiers for size, headquarters, task force, feint or dummy, status,
 * and text fields.
 *
 * TODO(#11): mobility and towed array modifiers are not drawn, and the fully
 * capable and full to capacity statuses draw the same as present. Joker and
 * faker use the hostile frame with a letter.
 */
object SymbolRenderer {

    private const val BLACK = SymbolDrawing.BLACK
    private const val LABEL_SIZE = 28f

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
     * Control points share one marker: a box holding the abbreviation, with a
     * tip that sits on the location. A point target is the standard's cross.
     * TODO(#11): draw each control point with its own shape from the standard.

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
        if (labels.designation.isNotBlank()) {
            elements += Element.Label(labels.designation.trim(), frame.right + 8f, 82f, LABEL_SIZE, TextAnchor.START)
        }
        return SymbolDrawing(elements, checkNotNull(SymbolDrawing.boundsOf(elements)), 100f, anchorY, frame,
            recognized = measure != null, name = measure?.name ?: "Unlisted control point")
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
