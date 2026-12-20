package org.gridfield.app.map

import org.gridfield.app.data.GraphicKind
import org.gridfield.app.data.Mission
import org.gridfield.app.data.MissionGraphic
import org.gridfield.app.data.MissionSymbol
import org.gridfield.app.symbology.ControlMeasures
import org.gridfield.app.symbology.GraphicLayout
import org.gridfield.app.symbology.MeasureStyle
import org.gridfield.app.symbology.Sidc
import org.gridfield.app.symbology.SymbolLabels
import org.gridfield.app.symbology.TextField
import org.gridfield.app.symbology.SymbolRenderer
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Describes the visible mission diagrams for the 3D view. Symbols travel as SVG
 * pictures with their size and map anchor. Graphics travel as plain coordinates
 * and a style, because their arrowheads and front line marks are sized in screen
 * pixels and the 3D view has to rebuild them as its zoom changes.
 */
internal object MissionScene {
    /** Screen pixels per symbol drawing unit, the same size the flat map uses up close. */
    private const val SYMBOL_SCALE = 62f / 200f
    private const val SVG_PAD = 4f

    fun build(missions: List<Mission>): JSONObject {
        val images = JSONObject()
        val symbols = JSONArray()
        val graphics = JSONArray()
        val items = missions.filter(Mission::visible).flatMap { it.items }
        for (item in items) when (item) {
            is MissionSymbol -> {
                val labels = item.labels
                val key = (listOf(item.sidc, labels.designation, labels.higherFormation, labels.quantity,
                    labels.additionalInfo) + TextField.entries.map { labels[it] }).joinToString("\u001f")
                if (!images.has(key)) images.put(key, image(item.sidc, labels))
                symbols.put(JSONObject().put("id", item.id).put("image", key)
                    .put("at", JSONArray().put(item.point.lon).put(item.point.lat)))
            }
            is MissionGraphic -> if (item.points.size >= item.kind.minimumPoints) graphics.put(graphic(item))
        }
        return JSONObject().put("images", images).put("symbols", symbols).put("graphics", graphics)
    }

    private fun image(code: String, labels: SymbolLabels): JSONObject {
        val drawing = Sidc.parseOrNull(code)?.let { runCatching { SymbolRenderer.render(it, labels) }.getOrNull() }
            ?: SymbolRenderer.render(Sidc.parse("SUGP------"), labels)
        val left = drawing.bounds.left - SVG_PAD
        val top = drawing.bounds.top - SVG_PAD
        return JSONObject().put("svg", drawing.toSvg())
            .put("width", ((drawing.bounds.width + SVG_PAD * 2) * SYMBOL_SCALE).toDouble())
            .put("height", ((drawing.bounds.height + SVG_PAD * 2) * SYMBOL_SCALE).toDouble())
            .put("anchorX", ((drawing.anchorX - left) * SYMBOL_SCALE).toDouble())
            .put("anchorY", ((drawing.anchorY - top) * SYMBOL_SCALE).toDouble())
    }

    private fun graphic(item: MissionGraphic): JSONObject {
        val sidc = item.sidc?.let(Sidc::parseOrNull)
        val measure = sidc?.let(ControlMeasures::find)
        val color = sidc?.let { ControlMeasures.color(it.affiliation.identity) } ?: MissionOverlay.INK
        val caption = measure?.caption(item.label, item.effectiveFrom, item.effectiveTo) ?: item.label
        val style = when (measure?.style ?: MeasureStyle.PLAIN) {
            MeasureStyle.PLAIN -> "plain"
            MeasureStyle.FRONT_LINE -> "front"
            MeasureStyle.BOUNDARY -> "boundary"
            MeasureStyle.WIDE_ARROW, MeasureStyle.WIDE_MAIN_ARROW -> "wide"
            MeasureStyle.MAIN_ARROW -> "main"
        }
        val points = JSONArray()
        item.points.forEach { points.put(JSONArray().put(it.lon).put(it.lat)) }
        return JSONObject()
            .put("kind", when (item.kind) {
                GraphicKind.LINE, GraphicKind.FREEHAND -> "line"
                GraphicKind.ARROW -> "arrow"
                GraphicKind.AREA -> "area"
                GraphicKind.TEXT -> "text"
            })
            .put("points", points)
            .put("color", String.format(Locale.ROOT, "#%06x", color and 0xFFFFFF))
            .put("dashed", sidc?.anticipated == true)
            .put("style", style)
            .put("caption", if (item.kind == GraphicKind.TEXT) caption.ifBlank { "Label" } else caption)
            .put("other", item.otherLabel.trim())
            .put("echelon", sidc?.echelon?.takeIf { measure?.style == MeasureStyle.BOUNDARY }
                ?.let(GraphicLayout::echelonMark).orEmpty())
            .put("mainAttack", measure?.style == MeasureStyle.WIDE_MAIN_ARROW)
            .apply { item.widthMeters?.let { put("widthMeters", it) } }
    }
}
