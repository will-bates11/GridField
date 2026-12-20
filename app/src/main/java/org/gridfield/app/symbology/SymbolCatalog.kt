package org.gridfield.app.symbology

enum class SymbolGroup(val title: String) {
    GROUND_UNIT("Ground units"),
    GROUND_EQUIPMENT("Ground equipment"),
    INSTALLATION("Installations"),
    AIR("Air"),
    SPACE("Space"),
    SEA("Sea surface"),
    SUBSURFACE("Subsurface"),
    SOF("Special operations"),
    ACTIVITY("Stability operations"),
    EMERGENCY("Emergency management"),
    SIGNALS("Signals intelligence")
}

/** Which set of frames a symbol uses. The identity then picks the shape within the set. */
enum class FrameFamily(val code: Char) {
    UNIT('R'),
    EQUIPMENT('E'),
    AIR('A'),
    SUBSURFACE('U'),
    /** The subsurface frame left unfilled and outlined in the identity's color, as sea mines are. */
    MINE('M'),
    /** Drawn with no frame at all, as natural events are. */
    NONE('N')
}

/**
 * One point symbol of MIL-STD-2525C: where it sits in the hierarchy and its
 * icon, which is kept as text until it is drawn.
 */
class SymbolDef internal constructor(
    val key: String,
    val group: SymbolGroup,
    val family: FrameFamily,
    val name: String,
    /** Icon data for friend, hostile, neutral, and unknown, in that order. */
    private val variants: List<String>
) {
    val scheme: Char get() = key[0]
    /** Battle dimension, or the category letter in the schemes that have categories. */
    val dimension: Char get() = key[1]
    val function: String get() = key.substring(2)

    fun sidc(affiliation: Affiliation, status: Status = Status.PRESENT): Sidc =
        Sidc.of(scheme, affiliation, dimension, status, function)

    /** The icon as drawn inside the frame for [identity], with [frameFill] where it takes the frame's color. */
    fun icon(identity: Identity, frameFill: Int): List<Element> {
        val index = when (identity) {
            Identity.FRIEND -> 0
            Identity.HOSTILE -> 1
            Identity.NEUTRAL -> 2
            Identity.UNKNOWN -> 3
        }
        val data = variants[index].let { if (it == SAME) variants[0] else it }
        return IconData.parse(data, frameFill)
    }

    internal companion object {
        const val SAME = "="
    }
}

/** Reads the element lists that tools/symbols/generate.mjs writes. */
internal object IconData {
    fun parse(data: String, frameFill: Int): List<Element> =
        if (data.isEmpty()) emptyList() else data.split(';').map { element(it, frameFill) }

    private fun element(text: String, frameFill: Int): Element =
        if (text.startsWith("P,")) {
            val parts = text.split(',', limit = 5)
            val stroke = color(parts[2], frameFill)
            Element.Shape(ops(parts[4]), fill = color(parts[1], frameFill), stroke = stroke,
                strokeWidth = if (stroke == null) 0f else parts[3].toFloat())
        } else {
            require(text.startsWith("T,")) { "Unknown icon element." }
            val parts = text.split(',', limit = 7)
            val anchor = when (parts[2]) {
                "S" -> TextAnchor.START
                "E" -> TextAnchor.END
                else -> TextAnchor.MIDDLE
            }
            Element.Label(parts[6], parts[4].toFloat(), parts[5].toFloat(), parts[3].toFloat(), anchor,
                color(parts[1], frameFill) ?: SymbolDrawing.BLACK)
        }

    private fun color(code: String, frameFill: Int): Int? = when (code) {
        "-" -> null
        "F" -> frameFill
        "K" -> SymbolDrawing.BLACK
        "W" -> SymbolDrawing.WHITE
        else -> 0xFF000000.toInt() or code.toInt(16)
    }

    /** Parses commands such as `M125 80C150 80 150 120 125 120L75 120Z`. */
    private fun ops(text: String): List<PathOp> {
        val out = ArrayList<PathOp>()
        var i = 0
        val numbers = FloatArray(6)
        while (i < text.length) {
            val command = text[i++]
            val count = when (command) {
                'M', 'L' -> 2
                'C' -> 6
                'Z' -> 0
                else -> throw IllegalArgumentException("Unknown path command.")
            }
            for (n in 0 until count) {
                while (i < text.length && text[i] == ' ') i++
                val start = i
                while (i < text.length && (text[i] == '-' || text[i] == '.' || text[i] in '0'..'9')) i++
                numbers[n] = text.substring(start, i).toFloat()
            }
            out += when (command) {
                'M' -> PathOp.Move(numbers[0], numbers[1])
                'L' -> PathOp.Line(numbers[0], numbers[1])
                'C' -> PathOp.Cubic(numbers[0], numbers[1], numbers[2], numbers[3], numbers[4], numbers[5])
                else -> PathOp.Close
            }
        }
        return out
    }
}

/**
 * The point symbols of MIL-STD-2525C: warfighting, stability operations,
 * emergency management, and signals intelligence. The icons and names are
 * generated from the milsymbol project's tables and bundled as a resource, so
 * this needs no Android classes and loads the same way in a unit test.
 * A code the tables do not list falls back to its nearest listed parent.
 */
object SymbolCatalog {
    private const val RESOURCE = "/org/gridfield/app/symbology/symbols.tsv"
    private const val SCHEMES = "SOEI"

    val symbols: List<SymbolDef> by lazy(::load)

    private val byKey by lazy { symbols.associateBy(SymbolDef::key) }
    private val byGroup by lazy { symbols.groupBy(SymbolDef::group) }

    private fun load(): List<SymbolDef> {
        val stream = checkNotNull(SymbolCatalog::class.java.getResourceAsStream(RESOURCE)) { "Symbol data is missing." }
        val groups = SymbolGroup.entries.associateBy { it.name }
        val families = FrameFamily.entries.associateBy { it.code }
        return stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.filter { it.isNotEmpty() && !it.startsWith("#") }.map { line ->
                val columns = line.split('\t')
                check(columns.size == 8 && columns[0].length == 8 && columns[2].length == 1) { "Bad symbol data." }
                SymbolDef(columns[0], groups.getValue(columns[1]), families.getValue(columns[2][0]), columns[3],
                    columns.subList(4, 8))
            }.toList()
        }
    }

    data class Match(val def: SymbolDef, val exact: Boolean)

    /**
     * Finds the entry for a code. A function the tables do not list falls
     * back to its nearest listed parent in the hierarchy, so an unlisted kind
     * of mechanized infantry still draws as mechanized infantry.
     */
    fun find(sidc: Sidc): Match? {
        if (sidc.scheme !in SCHEMES) return null
        val prefix = "${sidc.scheme}${sidc.dimensionCode}"
        val function = sidc.function
        for (length in 6 downTo 0) {
            if (length < 6 && function[length] == '-') continue
            val key = prefix + function.take(length).padEnd(6, '-')
            byKey[key]?.let { return Match(it, exact = length == 6 || function.drop(length).all { c -> c == '-' }) }
        }
        return null
    }

    fun inGroup(group: SymbolGroup): List<SymbolDef> = byGroup[group].orEmpty()
}
