package org.gridfield.app

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

internal enum class Glyph {
    TOOLS, COLLAPSE, SYMBOL, LINE, ARROW, AREA, TEXT, DELETE, LAYERS, UNDO, DONE, CANCEL, FREEHAND, EDIT, REMOVE_POINT, MORE
}

/** Toolbar icons drawn in code on a 24 unit grid, so they scale cleanly and need no image assets. */
internal class ToolIcon(private val glyph: Glyph, color: Int) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    override fun draw(canvas: Canvas) {
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        canvas.save()
        canvas.translate(bounds.left + (bounds.width() - size) / 2f, bounds.top + (bounds.height() - size) / 2f)
        canvas.scale(size / 24f, size / 24f)
        when (glyph) {
            Glyph.TOOLS, Glyph.EDIT -> {
                canvas.drawPath(lines(5f, 19f, 6f, 15f, 16f, 5f, 19f, 8f, 9f, 18f, 5f, 19f), stroke)
                canvas.drawLine(14f, 7f, 17f, 10f, stroke)
            }
            Glyph.COLLAPSE -> canvas.drawPath(lines(6f, 9f, 12f, 15f, 18f, 9f), stroke)
            Glyph.SYMBOL -> {
                canvas.drawRect(3f, 6f, 21f, 18f, stroke)
                canvas.drawLine(3f, 6f, 21f, 18f, stroke)
                canvas.drawLine(21f, 6f, 3f, 18f, stroke)
            }
            Glyph.LINE -> {
                canvas.drawPath(lines(4f, 18f, 10f, 8f, 15f, 15f, 20f, 6f), stroke)
                listOf(4f to 18f, 10f to 8f, 15f to 15f, 20f to 6f).forEach { canvas.drawCircle(it.first, it.second, 2f, fill) }
            }
            Glyph.ARROW -> {
                canvas.drawPath(lines(4f, 19f, 9f, 12f, 16f, 9f), stroke)
                canvas.drawPath(lines(21f, 5f, 18.5f, 13f, 13.5f, 6.5f).apply { close() }, fill)
            }
            Glyph.AREA -> {
                val outline = lines(5f, 9f, 13f, 4f, 20f, 10f, 17f, 19f, 7f, 18f).apply { close() }
                fill.alpha = 60
                canvas.drawPath(outline, fill)
                fill.alpha = 255
                canvas.drawPath(outline, stroke)
            }
            Glyph.TEXT -> {
                canvas.drawPath(lines(6f, 8f, 6f, 5f, 18f, 5f, 18f, 8f), stroke)
                canvas.drawLine(12f, 5f, 12f, 19f, stroke)
                canvas.drawLine(9f, 19f, 15f, 19f, stroke)
            }
            Glyph.DELETE -> {
                canvas.drawLine(4f, 7f, 20f, 7f, stroke)
                canvas.drawPath(lines(9f, 7f, 9f, 4f, 15f, 4f, 15f, 7f), stroke)
                canvas.drawPath(lines(6f, 7f, 7f, 20f, 17f, 20f, 18f, 7f), stroke)
                canvas.drawLine(10f, 11f, 10f, 16f, stroke)
                canvas.drawLine(14f, 11f, 14f, 16f, stroke)
            }
            Glyph.LAYERS -> {
                canvas.drawPath(lines(12f, 4f, 21f, 9f, 12f, 14f, 3f, 9f).apply { close() }, stroke)
                canvas.drawPath(lines(3f, 13f, 12f, 18f, 21f, 13f), stroke)
                canvas.drawPath(lines(3f, 17f, 12f, 22f, 21f, 17f), stroke)
            }
            Glyph.UNDO -> {
                canvas.drawArc(RectF(6f, 8f, 20f, 20f), 200f, 220f, false, stroke)
                canvas.drawPath(lines(3f, 8f, 9.5f, 8f, 6f, 14f).apply { close() }, fill)
            }
            Glyph.DONE -> canvas.drawPath(lines(4f, 12.5f, 9.5f, 18f, 20f, 6.5f), stroke.apply { strokeWidth = 2.6f })
            Glyph.CANCEL -> {
                canvas.drawLine(6f, 6f, 18f, 18f, stroke)
                canvas.drawLine(18f, 6f, 6f, 18f, stroke)
            }
            Glyph.FREEHAND -> canvas.drawPath(Path().apply {
                moveTo(3f, 16f)
                cubicTo(6f, 4f, 10f, 4f, 11f, 12f)
                cubicTo(12f, 20f, 16f, 20f, 21f, 7f)
            }, stroke)
            Glyph.REMOVE_POINT -> {
                canvas.drawCircle(12f, 12f, 8f, stroke)
                canvas.drawLine(8f, 12f, 16f, 12f, stroke)
            }
            Glyph.MORE -> listOf(6f, 12f, 18f).forEach { canvas.drawCircle(12f, it, 1.8f, fill) }
        }
        canvas.restore()
    }

    private fun lines(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
