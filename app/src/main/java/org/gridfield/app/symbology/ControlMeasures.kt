package org.gridfield.app.symbology

enum class MeasureGeometry { POINT, LINE, AREA, ARROW }

/** How a line or arrow is decorated beyond a plain stroke. */
enum class MeasureStyle {
    PLAIN, FRONT_LINE, BOUNDARY, WIDE_ARROW, WIDE_MAIN_ARROW, MAIN_ARROW;

    /** An axis of advance, drawn as an outlined arrow that can be given a ground width. */
    val wide get() = this == WIDE_ARROW || this == WIDE_MAIN_ARROW
}

/**
 * A MIL-STD-2525C tactical graphic the diagram layer can draw. [category] is
 * position 3 of the code (G for maneuver and general, F for fire support).
 */
class ControlMeasure(
    val category: Char,
    function: String,
    val name: String,
    val geometry: MeasureGeometry,
    /** The text the standard prints with the graphic, ahead of the user's own label. */
    val abbreviation: String = "",
    val style: MeasureStyle = MeasureStyle.PLAIN
) {
    val function: String = function.padEnd(6, '-')
    val key get() = "$category$function"

    fun sidc(affiliation: Affiliation, status: Status = Status.PRESENT): Sidc =
        Sidc.of(Sidc.TACTICAL_GRAPHIC, affiliation, category, status, function)

    /** Fire support lines and areas are the graphics the standard gives an effective date-time group. */
    val timed get() = category == 'F' && geometry != MeasureGeometry.POINT

    /**
     * The caption drawn on the map, such as "PL RED" or "OBJ IRON". A timed
     * graphic adds its effective period on a second line.
     */
    fun caption(label: String, from: String = "", to: String = ""): String {
        val name = listOf(abbreviation, label.trim()).filter(String::isNotEmpty).joinToString(" ")
        val period = if (timed) listOf(from.trim(), to.trim()).filter(String::isNotEmpty).joinToString(" - ") else ""
        return listOf(name, period).filter(String::isNotEmpty).joinToString("\n")
    }
}

/**
 * How a boundary and an axis of advance are laid out on screen. The flat map
 * and the 3D view both follow these numbers so a diagram looks the same in each.
 */
object GraphicLayout {
    /** Screen width of an axis of advance that has no ground width set. */
    const val DEFAULT_AXIS_WIDTH = 17f
    const val MAX_AXIS_WIDTH = 400f
    /** A boundary longer than this on screen repeats its marks along its length. */
    const val REPEAT_LENGTH = 700f
    /** Head length and half width of an axis of advance at the default shaft width. */
    const val HEAD_LENGTH = 30f
    const val HEAD_HALF = 19f
    /**
     * A main attack closes its shaft with a point inside the head. This is how
     * far that point sits ahead of the head's base, as a share of the head's length.
     */
    const val MAIN_NOTCH = 0.45f

    /** Where along a boundary its size mark and unit names go, as fractions of its length. */
    fun boundaryStations(screenLength: Float): List<Float> =
        if (screenLength > REPEAT_LENGTH) listOf(0.2f, 0.5f, 0.8f) else listOf(0.5f)

    /** The gap between a boundary and the unit names beside it. */
    const val SIDE_GAP = 10f

    /**
     * How far from a boundary the middle of a unit name sits, so the whole name
     * clears the line whichever way the line runs. [nx] and [ny] are the line's
     * unit normal in the frame the text is upright in.
     */
    fun sideReach(nx: Float, ny: Float, width: Float, height: Float): Float =
        SIDE_GAP + (kotlin.math.abs(nx) * width + kotlin.math.abs(ny) * height) / 2f

    /** The shaft width in screen units for an axis that is [meters] wide on the ground. */
    fun axisWidth(meters: Double?, metersPerUnit: Double): Float =
        if (meters == null || metersPerUnit <= 0.0) DEFAULT_AXIS_WIDTH
        else (meters / metersPerUnit).toFloat().coerceIn(DEFAULT_AXIS_WIDTH, MAX_AXIS_WIDTH)

    /**
     * The size mark the standard prints across a boundary: dots up to platoon,
     * bars up to regiment, and crosses from brigade up.
     */
    fun echelonMark(echelon: Echelon): String = when (echelon) {
        Echelon.TEAM -> "\u00D8"
        Echelon.SQUAD, Echelon.SECTION, Echelon.PLATOON -> "\u25CF".repeat(echelon.ordinal)
        Echelon.COMPANY, Echelon.BATTALION, Echelon.REGIMENT -> "I".repeat(echelon.ordinal - Echelon.PLATOON.ordinal)
        Echelon.COMMAND -> "++"
        else -> "X".repeat(echelon.ordinal - Echelon.REGIMENT.ordinal)
    }
}

object ControlMeasures {
    val all: List<ControlMeasure> = listOf(
        // Lines.
        ControlMeasure('G', "GLB", "Boundary", MeasureGeometry.LINE, style = MeasureStyle.BOUNDARY),
        ControlMeasure('G', "GLP", "Phase line", MeasureGeometry.LINE, "PL"),
        ControlMeasure('G', "GLL", "Light line", MeasureGeometry.LINE, "LL"),
        ControlMeasure('G', "GLF", "Forward line of own troops", MeasureGeometry.LINE, "FLOT", MeasureStyle.FRONT_LINE),
        ControlMeasure('G', "GLC", "Line of contact", MeasureGeometry.LINE, "LC"),
        ControlMeasure('G', "OLT", "Line of departure", MeasureGeometry.LINE, "LD"),
        ControlMeasure('G', "OLC", "Line of departure and line of contact", MeasureGeometry.LINE, "LD/LC"),
        ControlMeasure('G', "OLL", "Limit of advance", MeasureGeometry.LINE, "LOA"),
        ControlMeasure('G', "OLF", "Final coordination line", MeasureGeometry.LINE, "FCL"),
        ControlMeasure('G', "OLP", "Probable line of deployment", MeasureGeometry.LINE, "PLD"),
        ControlMeasure('F', "LCF", "Fire support coordination line", MeasureGeometry.LINE, "FSCL"),
        ControlMeasure('F', "LCC", "Coordinated fire line", MeasureGeometry.LINE, "CFL"),
        ControlMeasure('F', "LCN", "No-fire line", MeasureGeometry.LINE, "NFL"),
        ControlMeasure('F', "LCR", "Restrictive fire line", MeasureGeometry.LINE, "RFL"),

        // Areas.
        ControlMeasure('G', "GAG", "General area", MeasureGeometry.AREA),
        ControlMeasure('G', "SAO", "Area of operations", MeasureGeometry.AREA, "AO"),
        ControlMeasure('G', "GAA", "Assembly area", MeasureGeometry.AREA, "AA"),
        ControlMeasure('G', "GAE", "Engagement area", MeasureGeometry.AREA, "EA"),
        ControlMeasure('G', "OAO", "Objective", MeasureGeometry.AREA, "OBJ"),
        ControlMeasure('G', "OAA", "Assault position", MeasureGeometry.AREA, "ASLT PSN"),
        ControlMeasure('G', "OAK", "Attack position", MeasureGeometry.AREA, "ATK"),
        ControlMeasure('G', "DAB", "Battle position", MeasureGeometry.AREA, "BP"),
        ControlMeasure('G', "GAL", "Landing zone", MeasureGeometry.AREA, "LZ"),
        ControlMeasure('G', "GAP", "Pickup zone", MeasureGeometry.AREA, "PZ"),
        ControlMeasure('G', "GAD", "Drop zone", MeasureGeometry.AREA, "DZ"),
        ControlMeasure('G', "SAN", "Named area of interest", MeasureGeometry.AREA, "NAI"),
        ControlMeasure('G', "SAT", "Targeted area of interest", MeasureGeometry.AREA, "TAI"),
        ControlMeasure('F', "ACNI", "No-fire area", MeasureGeometry.AREA, "NFA"),
        ControlMeasure('F', "ACRI", "Restrictive fire area", MeasureGeometry.AREA, "RFA"),
        ControlMeasure('F', "ACFI", "Free fire area", MeasureGeometry.AREA, "FFA"),

        // Arrows.
        ControlMeasure('G', "OLKGS", "Direction of attack, supporting", MeasureGeometry.ARROW),
        ControlMeasure('G', "OLKGM", "Direction of attack, main", MeasureGeometry.ARROW, style = MeasureStyle.MAIN_ARROW),
        ControlMeasure('G', "OLAGS", "Axis of advance, supporting attack", MeasureGeometry.ARROW,
            style = MeasureStyle.WIDE_ARROW),
        ControlMeasure('G', "OLAGM", "Axis of advance, main attack", MeasureGeometry.ARROW,
            style = MeasureStyle.WIDE_MAIN_ARROW),
        ControlMeasure('G', "OLKA", "Direction of attack, aviation", MeasureGeometry.ARROW),

        // Points.
        ControlMeasure('G', "GPPK", "Checkpoint", MeasureGeometry.POINT, "CKP"),
        ControlMeasure('G', "GPPC", "Contact point", MeasureGeometry.POINT, "CP"),
        ControlMeasure('G', "GPPO", "Coordination point", MeasureGeometry.POINT, "CRD"),
        ControlMeasure('G', "GPPD", "Decision point", MeasureGeometry.POINT, "DP"),
        ControlMeasure('G', "GPPL", "Linkup point", MeasureGeometry.POINT, "LU"),
        ControlMeasure('G', "GPPP", "Passage point", MeasureGeometry.POINT, "PP"),
        ControlMeasure('G', "GPPR", "Rally point", MeasureGeometry.POINT, "RLY"),
        ControlMeasure('G', "GPPE", "Release point", MeasureGeometry.POINT, "RP"),
        ControlMeasure('G', "GPPS", "Start point", MeasureGeometry.POINT, "SP"),
        ControlMeasure('F', "PTS", "Point target", MeasureGeometry.POINT, "TGT")
    )

    private val byKey = all.associateBy(ControlMeasure::key)

    fun find(sidc: Sidc): ControlMeasure? =
        if (sidc.isTacticalGraphic) byKey["${sidc.dimensionCode}${sidc.function}"] else null

    fun of(geometry: MeasureGeometry) = all.filter { it.geometry == geometry }

    /** Line colors for drawn graphics, by identity. */
    fun color(identity: Identity): Int = when (identity) {
        Identity.FRIEND -> 0xFF0B4FA8.toInt()
        Identity.HOSTILE -> 0xFFC81E1E.toInt()
        Identity.NEUTRAL -> 0xFF147A2E.toInt()
        Identity.UNKNOWN -> 0xFF8A6D00.toInt()
    }
}
