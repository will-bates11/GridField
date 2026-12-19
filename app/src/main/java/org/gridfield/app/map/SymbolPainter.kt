package org.gridfield.app.map

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import org.gridfield.app.symbology.Element
import org.gridfield.app.symbology.PathOp
import org.gridfield.app.symbology.SymbolDrawing
import org.gridfield.app.symbology.TextAnchor

/** Draws a [SymbolDrawing] on an Android canvas. Paths are converted once and reused. */
internal class SymbolPainter(val drawing: SymbolDrawing) {
    private class Prepared(val path: Path?, val element: Element)

    private val prepared = drawing.elements.map { element ->
        Prepared((element as? Element.Shape)?.let { toPath(it.ops) }, element)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val dash = DashPathEffect(
        floatArrayOf(SymbolDrawing.DASH_ON.toFloat(), SymbolDrawing.DASH_OFF.toFloat()), 0f
    )

    /** Draws with the symbol's anchor at ([x], [y]). [scale] is pixels per symbol unit. */
    fun draw(canvas: Canvas, x: Float, y: Float, scale: Float) {
        canvas.save()
        canvas.translate(x - drawing.anchorX * scale, y - drawing.anchorY * scale)
        canvas.scale(scale, scale)
        prepared.forEach { item ->
            when (val element = item.element) {
                is Element.Shape -> {
                    val path = item.path ?: return@forEach
                    paint.pathEffect = null
                    element.fill?.let {
                        paint.style = Paint.Style.FILL
                        paint.color = it
                        canvas.drawPath(path, paint)
                    }
                    element.stroke?.let {
                        paint.style = Paint.Style.STROKE
                        paint.color = it
                        paint.strokeWidth = element.strokeWidth
                        paint.pathEffect = if (element.dashed) dash else null
                        canvas.drawPath(path, paint)
                    }
                }
                is Element.Label -> {
                    paint.pathEffect = null
                    paint.typeface = if (element.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    paint.textSize = element.size
                    paint.textAlign = when (element.anchor) {
                        TextAnchor.START -> Paint.Align.LEFT
                        TextAnchor.MIDDLE -> Paint.Align.CENTER
                        TextAnchor.END -> Paint.Align.RIGHT
                    }
                    // A light halo keeps text modifiers readable over imagery.
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 5f
                    paint.color = 0xE6FFFFFF.toInt()
                    canvas.drawText(element.text, element.x, element.y, paint)
                    paint.style = Paint.Style.FILL
                    paint.color = element.color
                    canvas.drawText(element.text, element.x, element.y, paint)
                }
            }
        }
        canvas.restore()
    }

    private fun toPath(ops: List<PathOp>) = Path().apply {
        ops.forEach { op ->
            when (op) {
                is PathOp.Move -> moveTo(op.x, op.y)
                is PathOp.Line -> lineTo(op.x, op.y)
                is PathOp.Cubic -> cubicTo(op.x1, op.y1, op.x2, op.y2, op.x, op.y)
                PathOp.Close -> close()
            }
        }
    }
}

/** Shows a symbol fitted inside the drawable's bounds, for pickers and dialogs. */
internal class SymbolDrawable(drawing: SymbolDrawing, private val size: Int) : Drawable() {
    private val painter = SymbolPainter(drawing)

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size

    override fun draw(canvas: Canvas) {
        val box = painter.drawing.bounds
        val scale = minOf(bounds.width() / (box.width + 8f), bounds.height() / (box.height + 8f))
        val left = bounds.left + (bounds.width() - box.width * scale) / 2f - box.left * scale
        val top = bounds.top + (bounds.height() - box.height * scale) / 2f - box.top * scale
        painter.draw(canvas, left + painter.drawing.anchorX * scale, top + painter.drawing.anchorY * scale, scale)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
