package org.gridfield.app.symbology

/** The other text fields of the standard, by their field letter. */
enum class TextField(val key: String, val letter: String, val title: String, val limit: Int) {
    DATE_TIME("dateTime", "W", "Date-time group, such as 191400ZDEC26", 16),
    REINFORCED("reinforced", "F", "Reinforced or reduced", 2),
    STAFF_COMMENTS("staffComments", "G", "Staff comments", 20),
    TYPE("type", "V", "Type of equipment, such as M1A2", 24),
    ALTITUDE("altitudeDepth", "X", "Altitude or depth", 14),
    LOCATION("location", "Y", "Location", 19),
    SPEED("speed", "Z", "Speed", 8),
    EVALUATION("evaluationRating", "J", "Evaluation rating, such as B2", 2),
    EFFECTIVENESS("combatEffectiveness", "K", "Combat effectiveness", 5),
    SIGNATURE("signatureEquipment", "L", "Signature equipment (!)", 1),
    HOSTILE("hostile", "N", "Hostile equipment (ENY)", 3),
    IFF("iffSif", "P", "IFF or SIF", 5),
    SPECIAL_HEADQUARTERS("specialHeadquarters", "AA", "Special headquarters, drawn in the frame", 9);

    companion object {
        /** The stored values of [REINFORCED] and how each is drawn. */
        val REINFORCED_MARKS = mapOf("+" to "(+)", "-" to "(-)", "+-" to "(\u00B1)")
    }
}

/** The text modifiers shown around a symbol. Field letters are the standard's. */
data class SymbolLabels(
    /** Field T, unique designation, at the lower left. */
    val designation: String = "",
    /** Field M, higher formation, at the lower right. */
    val higherFormation: String = "",
    /** Field C, quantity of equipment, above the frame. */
    val quantity: String = "",
    /** Field H, additional information, at the right. */
    val additionalInfo: String = "",
    val more: Map<TextField, String> = emptyMap()
) {
    operator fun get(field: TextField): String = more[field]?.trim().orEmpty()
}

/**
 * Turns a symbol code into vector elements: frame, fill, function icon, and
 * the modifiers for size, headquarters, task force, feint or dummy, mobility,
 * status, and text fields.
 */
object SymbolRenderer {

    private const val BLACK = SymbolDrawing.BLACK
    private const val LABEL_SIZE = 28f
    private const val CAPABLE = 0xFF00FF00.toInt()
    private const val AT_CAPACITY = 0xFF00B4F0.toInt()
    private const val ROW_PITCH = 32f

    fun render(sidc: Sidc, labels: SymbolLabels = SymbolLabels()): SymbolDrawing {
        if (sidc.isTacticalGraphic) {
            val measure = ControlMeasures.find(sidc)
            require(measure == null || measure.geometry == MeasureGeometry.POINT) {
                "Line and area graphics are drawn as map geometry, not as point symbols."
            }
            return controlPoint(sidc, measure, labels)
        }
        val match = SymbolCatalog.find(sidc)
        val frame = Frame.of(sidc, match?.def?.family)
        // Natural events and a few tracks are drawn as a bare icon.
        val framed = match?.def?.family != FrameFamily.NONE
        val elements = mutableListOf<Element>()
        val uncertain = sidc.affiliation.uncertain || sidc.anticipated

        val mine = match?.def?.family == FrameFamily.MINE
        if (framed) {
            if (!mine) elements += Element.Shape(frame.area, fill = frame.fill)
            if ((sidc.isWarfighting || sidc.isSignals) && sidc.dimension == Dimension.SPACE) {
                elements += Element.Shape(Frame.spaceCap(frame.identity), fill = BLACK)
            }
            elements += Element.Shape(frame.outline, stroke = if (mine) Frame.mineOutline(frame.fillIdentity) else BLACK,
                dashed = uncertain)
        }
        // Violent, operational, and rape activities are marked at the corners of the frame.
        if (sidc.isStability && sidc.dimensionCode in "VOR") {
            elements += Element.Shape(activityCorners(frame.identity), fill = BLACK)
        }
        if (labels[TextField.SPECIAL_HEADQUARTERS].isEmpty()) {
            match?.let { elements += it.def.icon(frame.identity, frame.fill) }
        } else {
            // A special headquarters is named inside the frame in place of an icon.
            val name = labels[TextField.SPECIAL_HEADQUARTERS]
            val size = when { name.length <= 2 -> 42f; name.length == 3 -> 36f; name.length <= 5 -> 28f; else -> 20f }
            elements += Element.Label(name, 100f, 100f + size * 0.35f, size)
        }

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
            // Marks with raised ends or wheels on the axle start lower so they clear the frame.
            val drop = when (mobility) {
                Mobility.OVER_SNOW, Mobility.SLED -> 19f
                Mobility.TOWED, Mobility.TOWED_ARRAY_SHORT, Mobility.TOWED_ARRAY_LONG -> 8f
                Mobility.PACK_ANIMALS -> 6f
                else -> 3f
            }
            val marks = mobilityMarks(mobility, below + drop)
            elements += marks
            below = checkNotNull(SymbolDrawing.boundsOf(marks)).bottom
        }
        // Fully capable and full to capacity have no mark of their own. The standard's
        // alternative display for condition is a colored bar under the frame.
        val condition = when (sidc.status) {
            Status.FULLY_CAPABLE -> CAPABLE
            Status.FULL_TO_CAPACITY -> AT_CAPACITY
            else -> null
        }
        condition?.let {
            elements += Element.Shape(path { rect(box.left, below + 6f, box.right, below + 24f) },
                fill = it, stroke = BLACK, strokeWidth = 3f)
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
        // The standard stacks the text fields in five rows on each side of the frame.
        fun joined(vararg parts: String) = parts.map(String::trim).filter(String::isNotEmpty).joinToString("/")
        val country = sidc.country
        val left = listOf(
            labels[TextField.DATE_TIME],
            joined(labels[TextField.ALTITUDE], labels[TextField.LOCATION]),
            labels[TextField.TYPE],
            labels.designation.trim(),
            labels[TextField.SPEED]
        )
        val right = listOf(
            listOf(TextField.REINFORCED_MARKS[labels[TextField.REINFORCED]].orEmpty(), country)
                .filter(String::isNotEmpty).joinToString(" "),
            labels[TextField.STAFF_COMMENTS],
            labels.additionalInfo.trim(),
            labels.higherFormation.trim(),
            joined(labels[TextField.EVALUATION], labels[TextField.EFFECTIVENESS], labels[TextField.SIGNATURE],
                labels[TextField.HOSTILE], labels[TextField.IFF])
        )
        left.forEachIndexed { row, text ->
            if (text.isNotEmpty()) {
                elements += Element.Label(text, box.left - 8f, rowBaseline(row), LABEL_SIZE, TextAnchor.END)
            }
        }
        right.forEachIndexed { row, text ->
            // The first row moves over when an exercise letter already sits beside the frame.
            val x = box.right + 8f + if (row == 0 && marker != null) 30f else 0f
            if (text.isNotEmpty()) elements += Element.Label(text, x, rowBaseline(row), LABEL_SIZE, TextAnchor.START)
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
     * sits on the location. A contact point is a box on a stem holding its
     * number. A coordination point is a crossed circle, a decision point is a
     * star holding its number, and a point target is a cross.
     */
    private fun controlPoint(sidc: Sidc, measure: ControlMeasure?, labels: SymbolLabels): SymbolDrawing {
        val color = ControlMeasures.color(sidc.affiliation.identity)
        val elements = mutableListOf<Element>()
        val frame: Bounds
        var anchorY = 100f
        var beside = true
        fun outlined(shape: List<PathOp>) {
            elements += Element.Shape(shape, fill = SymbolDrawing.WHITE)
            elements += Element.Shape(shape, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
        }
        when (measure?.key) {
            "FPTS---" -> {
                elements += Element.Shape(path {
                    move(100f, 50f); line(100f, 150f)
                    move(50f, 100f); line(150f, 100f)
                }, stroke = color, strokeWidth = 5f, dashed = sidc.anticipated)
                frame = Bounds(60f, 50f, 112f, 150f)
            }
            "GGPPO--" -> {
                outlined(path { circle(100f, 100f, 50f) })
                elements += Element.Shape(path {
                    move(65f, 65f); line(135f, 135f)
                    move(135f, 65f); line(65f, 135f)
                }, stroke = color, strokeWidth = 5f)
                frame = Bounds(50f, 50f, 150f, 150f)
                // The standard gives a coordination point no text.
                beside = false
            }
            "GGPPD--" -> {
                outlined(path {
                    polyline(100f, 25.6f, 117.1f, 76.5f, 170.8f, 77f, 127.6f, 109f, 143.7f, 160.2f,
                        100f, 129f, 56.3f, 160.2f, 72.4f, 109f, 29.2f, 77f, 82.9f, 76.5f).close()
                })
                inside(labels.designation, 115f)?.let { elements += it.copy(color = color) }
                frame = Bounds(29f, 25f, 171f, 161f)
                beside = false
            }
            "GGPPC--" -> {
                outlined(path { rect(55f, 50f, 145f, 125f) })
                elements += Element.Shape(path { move(100f, 125f); line(100f, 160f) }, stroke = color, strokeWidth = 5f)
                inside(labels.designation, 99f)?.let { elements += it.copy(color = color) }
                frame = Bounds(55f, 50f, 145f, 160f)
                anchorY = 160f
                beside = false
            }
            else -> {
                outlined(path { polyline(55f, 40f, 145f, 40f, 145f, 105f, 100f, 160f, 55f, 105f).close() })
                val text = measure?.abbreviation.orEmpty()
                val size = if (text.length <= 2) 38f else 30f
                elements += Element.Label(text, 100f, 72f + size * 0.35f, size, color = color)
                frame = Bounds(55f, 40f, 145f, 160f)
                anchorY = 160f
            }
        }
        if (beside && labels.designation.isNotBlank()) {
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

    private fun rowBaseline(row: Int) = 100f + (row - 2) * ROW_PITCH + 10f

    /** The four filled marks at the corners of an activity's frame. */
    private fun activityCorners(identity: Identity): List<PathOp> = path {
        fun square(x: Float, y: Float) = rect(x, y, x + 15f, y + 15f)
        fun diamond(cx: Float, cy: Float) =
            polyline(cx, cy - 10.6f, cx + 10.6f, cy, cx, cy + 10.6f, cx - 10.6f, cy).close()
        when (identity) {
            Identity.FRIEND -> { square(25f, 50f); square(160f, 50f); square(25f, 135f); square(160f, 135f) }
            Identity.NEUTRAL -> { square(45f, 45f); square(140f, 45f); square(45f, 140f); square(140f, 140f) }
            Identity.HOSTILE -> { diamond(100f, 38.6f); diamond(38.6f, 100f); diamond(161.4f, 100f); diamond(100f, 161.4f) }
            Identity.UNKNOWN -> { square(92.5f, 31.5f); square(31.5f, 92.5f); square(152.5f, 92.5f); square(92.5f, 153.5f) }
        }
    }

    /** Mobility marks hang from [top], which sits just under the frame. */
    private fun mobilityMarks(mobility: Mobility, top: Float): List<Element> {
        val out = mutableListOf<Element>()
        fun stroke(block: PathBuilder.() -> Unit) { out += Element.Shape(path(block), stroke = BLACK) }
        fun solid(block: PathBuilder.() -> Unit) { out += Element.Shape(path(block), fill = BLACK, stroke = BLACK, strokeWidth = 2f) }
        fun wheel(x: Float, y: Float = top + 8f) = stroke { circle(x, y, 8f) }
        fun track(from: Float) = stroke {
            move(from, top); line(153f, top)
            cubic(168f, top, 168f, top + 15f, 153f, top + 15f)
            line(from, top + 15f)
            cubic(from - 15f, top + 15f, from - 15f, top, from, top)
            close()
        }
        fun square(x: Float) = solid { rect(x - 5f, top, x + 5f, top + 10f) }
        fun diamond(x: Float) = solid { polyline(x, top, x + 5f, top + 5f, x, top + 10f, x - 5f, top + 5f).close() }
        when (mobility) {
            Mobility.WHEELED -> {
                stroke { move(53f, top); line(147f, top) }
                wheel(58f); wheel(142f)
            }
            Mobility.CROSS_COUNTRY -> {
                stroke { move(53f, top); line(147f, top) }
                wheel(58f); wheel(100f); wheel(142f)
            }
            Mobility.TRACKED -> track(53f)
            Mobility.WHEELED_AND_TRACKED -> {
                wheel(58f)
                track(83f)
            }
            Mobility.TOWED -> {
                stroke { move(66f, top); line(134f, top) }
                wheel(58f, top); wheel(142f, top)
            }
            Mobility.RAIL -> {
                stroke { move(53f, top); line(149f, top) }
                listOf(58f, 73f, 127f, 142f).forEach { wheel(it) }
            }
            Mobility.OVER_SNOW -> stroke { polyline(50f, top - 10f, 60f, top, 150f, top) }
            Mobility.SLED -> stroke {
                move(145f, top - 15f)
                cubic(160f, top - 15f, 160f, top, 145f, top)
                line(55f, top)
                cubic(40f, top, 40f, top - 15f, 55f, top - 15f)
            }
            Mobility.PACK_ANIMALS -> stroke { polyline(80f, top + 20f, 90f, top, 100f, top + 20f, 110f, top, 120f, top + 20f) }
            Mobility.BARGE -> stroke {
                move(50f, top); line(150f, top)
                cubic(150f, top + 13f, 50f, top + 13f, 50f, top)
                close()
            }
            Mobility.AMPHIBIOUS -> stroke {
                move(65f, top + 10f)
                repeat(7) { index ->
                    val x = 65f + index * 10f
                    val bend = if (index % 2 == 0) top else top + 20f
                    cubic(x, bend, x + 10f, bend, x + 10f, top + 10f)
                }
            }
            Mobility.TOWED_ARRAY_SHORT -> {
                stroke { move(50f, top + 5f); line(150f, top + 5f) }
                square(55f); diamond(100f); square(145f)
            }
            Mobility.TOWED_ARRAY_LONG -> {
                stroke { move(50f, top + 5f); line(150f, top + 5f) }
                square(55f); diamond(75f); square(100f); diamond(125f); square(145f)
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
