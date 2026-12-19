package org.gridfield.app.map

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import mil.nga.mgrs.grid.GridType
import mil.nga.mgrs.tile.MGRSTileProvider
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay

internal fun createMgrsOverlay(map: MapView): TilesOverlay {
    // Both overlays use the same XYZ/Web Mercator tile positions. The NGA renderer
    // projects the grid into each transparent tile, including GZD exceptions and
    // clipping at zone edges. One worker owns NGA's mutable style/paint cache.
    val tileSource = XYTileSource("NGA MGRS", 1, 22, 256, ".png", emptyArray())
    val module = object : MapTileModuleProviderBase(1, 64) {
        private val renderer = createMgrsRenderer()
        private val emptyTile = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        override fun getName() = "MGRS grid"
        override fun getThreadGroupName() = "MGRS rasterization"
        override fun getUsesDataConnection() = false
        override fun getMinimumZoomLevel() = 1
        override fun getMaximumZoomLevel() = 22
        override fun setTileSource(tileSource: ITileSource?) = Unit
        override fun getTileLoader(): TileLoader = object : TileLoader() {
            override fun loadTile(pMapTileIndex: Long): Drawable {
                val bitmap = renderer.drawTile(
                    MapTileIndex.getX(pMapTileIndex),
                    MapTileIndex.getY(pMapTileIndex),
                    MapTileIndex.getZoom(pMapTileIndex)
                ) ?: emptyTile
                return BitmapDrawable(map.resources, bitmap)
            }
        }
    }
    val provider = MapTileProviderArray(tileSource, null, arrayOf(module)).apply {
        tileRequestCompleteHandlers.add(map.tileRequestCompleteHandler)
        setUseDataConnection(false)
        ensureCapacity(48)
    }
    return TilesOverlay(provider, map.context, true, false).apply {
        loadingBackgroundColor = Color.TRANSPARENT
        loadingLineColor = Color.TRANSPARENT
        setOptionsMenuEnabled(false)
    }
}

internal fun createMgrsRenderer(): MGRSTileProvider {
    val renderer = MGRSTileProvider.create(256)
    val grids = renderer.grids
    val detail = listOf(GridType.TEN_KILOMETER, GridType.KILOMETER, GridType.HUNDRED_METER, GridType.TEN_METER)
    detail.forEach { grids.enableLabeler(it) }
    grids.setLabelMaxZoom(GridType.GZD, 6)
    grids.setLabelMaxZoom(GridType.HUNDRED_KILOMETER, 11)
    GridType.entries.forEach { grid ->
        GridType.entries.forEach { line ->
            val major = line == GridType.GZD || line == GridType.HUNDRED_KILOMETER
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (major) Color.rgb(212, 250, 153) else Color.rgb(196, 229, 154)
                alpha = if (major) 220 else 148
                strokeWidth = if (major) 1.55f else 0.8f
                style = Paint.Style.STROKE
                setShadowLayer(if (major) 1.4f else 0.75f, 0f, 0f, 0xC414241A.toInt())
            }
            grids.setLinePaint(grid, line, paint)
        }
        if (grids.hasLabeler(grid)) {
            val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = if (grid == GridType.GZD || grid == GridType.HUNDRED_KILOMETER) 15f else 10.5f
                typeface = Typeface.create("monospace", Typeface.BOLD)
                color = Color.rgb(224, 255, 180)
                setShadowLayer(2.4f, 0f, 0f, Color.BLACK)
            }
            grids.setLabelPaint(grid, label)
        }
    }
    return renderer
}

internal fun gridSpacing(zoom: Double): String = when (zoom.toInt()) {
    in 0..4 -> "Grid zones"
    in 5..8 -> "100 km grid"
    in 9..11 -> "10 km grid"
    in 12..14 -> "1 km grid"
    in 15..17 -> "100 m grid"
    in 18..20 -> "10 m grid"
    else -> "1 m grid"
}
