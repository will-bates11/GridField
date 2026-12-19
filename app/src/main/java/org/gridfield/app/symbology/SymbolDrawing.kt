package org.gridfield.app.symbology

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Path commands in the symbol's own 200 by 200 unit space, centered on (100, 100). */
sealed interface PathOp {
    data class Move(val x: Float, val y: Float) : PathOp
    data class Line(val x: Float, val y: Float) : PathOp
    data class Cubic(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : PathOp
    data object Close : PathOp
}

enum class TextAnchor { START, MIDDLE, END }

sealed interface Element {
    data class Shape(
        val ops: List<PathOp>,
        val fill: Int? = null,
        val stroke: Int? = null,
        val strokeWidth: Float = SymbolDrawing.STROKE,
        val dashed: Boolean = false
    ) : Element

    /** [y] is the text baseline. */
    data class Label(
        val text: String,
        val x: Float,
        val y: Float,
        val size: Float,
        val anchor: TextAnchor = TextAnchor.MIDDLE,
        val color: Int = SymbolDrawing.BLACK,
        val bold: Boolean = true
    ) : Element
}

data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun union(other: Bounds) =
        Bounds(min(left, other.left), min(top, other.top), max(right, other.right), max(bottom, other.bottom))
}

/**
 * A rendered symbol: vector elements, their extent, and the point that sits on
 * the map location. Nothing here depends on Android, so it can be drawn on a
 * canvas, written as SVG, or checked in a unit test.
 */
data class SymbolDrawing(
    val elements: List<Element>,
    val bounds: Bounds,
    val anchorX: Float,
    val anchorY: Float,
    /** The frame's own extent, used to keep symbols a consistent size on the map. */
    val frame: Bounds,
    /** False when the function code is not in the catalog and only the frame was drawn. */
    val recognized: Boolean,
    val name: String
) {
    fun toSvg(): String = buildString {
        val pad = 4f
        val x = bounds.left - pad
        val y = bounds.top - pad
        val w = bounds.width + pad * 2
        val h = bounds.height + pad * 2
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"${n(x)} ${n(y)} ${n(w)} ${n(h)}\">")
        elements.forEach { element ->
            when (element) {
                is Element.Shape -> {
                    append("<path d=\"").append(pathData(element.ops)).append('"')
                    append(" fill=\"").append(element.fill?.let(::css) ?: "none").append('"')
                    if (element.stroke != null) {
                        append(" stroke=\"").append(css(element.stroke)).append('"')
                        append(" stroke-width=\"").append(n(element.strokeWidth)).append('"')
                        append(" stroke-linejoin=\"round\" stroke-linecap=\"round\"")
                        if (element.dashed) append(" stroke-dasharray=\"$DASH_ON $DASH_OFF\"")
                    }
                    append("/>")
                }
                is Element.Label -> {
                    val anchor = when (element.anchor) {
                        TextAnchor.START -> "start"
                        TextAnchor.MIDDLE -> "middle"
                        TextAnchor.END -> "end"
                    }
                    append("<text x=\"${n(element.x)}\" y=\"${n(element.y)}\" font-size=\"${n(element.size)}\"")
                    append(" font-family=\"sans-serif\" text-anchor=\"$anchor\" fill=\"${css(element.color)}\"")
                    if (element.bold) append(" font-weight=\"bold\"")
                    append('>').append(escape(element.text)).append("</text>")
                }
            }
        }
        append("</svg>")
    }

    companion object {
        const val STROKE = 4f
        const val DASH_ON = 12
        const val DASH_OFF = 8
        const val BLACK = 0xFF000000.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        /** Average glyph width as a share of the text size, used to estimate text extent. */
        const val GLYPH_WIDTH = 0.62f

        fun pathData(ops: List<PathOp>): String = ops.joinToString(" ") { op ->
            when (op) {
                is PathOp.Move -> "M ${n(op.x)},${n(op.y)}"
                is PathOp.Line -> "L ${n(op.x)},${n(op.y)}"
                is PathOp.Cubic -> "C ${n(op.x1)},${n(op.y1)} ${n(op.x2)},${n(op.y2)} ${n(op.x)},${n(op.y)}"
                PathOp.Close -> "Z"
            }
        }

        fun boundsOf(elements: List<Element>): Bounds? = elements.mapNotNull(::boundsOf).reduceOrNull(Bounds::union)

        fun boundsOf(element: Element): Bounds? = when (element) {
            is Element.Shape -> {
                val xs = mutableListOf<Float>()
                val ys = mutableListOf<Float>()
                element.ops.forEach { op ->
                    when (op) {
                        is PathOp.Move -> { xs += op.x; ys += op.y }
                        is PathOp.Line -> { xs += op.x; ys += op.y }
                        // Control points bound the curve, which is close enough for layout.
                        is PathOp.Cubic -> { xs += listOf(op.x1, op.x2, op.x); ys += listOf(op.y1, op.y2, op.y) }
                        PathOp.Close -> Unit
                    }
                }
                if (xs.isEmpty()) null else {
                    val half = if (element.stroke != null) element.strokeWidth / 2 else 0f
                    Bounds(xs.min() - half, ys.min() - half, xs.max() + half, ys.max() + half)
                }
            }
            is Element.Label -> {
                val width = element.text.length * element.size * GLYPH_WIDTH
                val left = when (element.anchor) {
                    TextAnchor.START -> element.x
                    TextAnchor.MIDDLE -> element.x - width / 2
                    TextAnchor.END -> element.x - width
                }
                Bounds(left, element.y - element.size * 0.8f, left + width, element.y + element.size * 0.22f)
            }
        }

        private fun n(value: Float): String =
            if (value == Math.rint(value.toDouble()).toFloat()) value.toInt().toString()
            else String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')

        private fun css(color: Int) = String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

        private fun escape(text: String) =
            text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
}

/** Collects path commands. Shared by the frame, icon, and modifier code. */
class PathBuilder {
    private val ops = mutableListOf<PathOp>()

    fun move(x: Float, y: Float) = apply { ops += PathOp.Move(x, y) }
    fun line(x: Float, y: Float) = apply { ops += PathOp.Line(x, y) }
    fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) =
        apply { ops += PathOp.Cubic(x1, y1, x2, y2, x, y) }
    fun close() = apply { ops += PathOp.Close }

    fun polyline(vararg coords: Float) = apply {
        move(coords[0], coords[1])
        for (i in 2 until coords.size step 2) line(coords[i], coords[i + 1])
    }

    fun rect(left: Float, top: Float, right: Float, bottom: Float) =
        polyline(left, top, right, top, right, bottom, left, bottom).close()

    fun circle(cx: Float, cy: Float, r: Float) = apply {
        val k = r * KAPPA
        move(cx + r, cy)
        cubic(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        cubic(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        cubic(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        cubic(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        close()
    }

    fun build(): List<PathOp> = ops.toList()

    companion object {
        /** Control point distance that makes a cubic approximate a quarter circle. */
        const val KAPPA = 0.5523f
    }
}

fun path(block: PathBuilder.() -> Unit): List<PathOp> = PathBuilder().apply(block).build()
