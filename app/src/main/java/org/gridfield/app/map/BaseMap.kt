package org.gridfield.app.map

import org.osmdroid.tileprovider.tilesource.XYTileSource

enum class BaseMap(val label: String, val credit: String, val source: XYTileSource) {
    STREET(
        "Street map", "© OpenStreetMap contributors",
        XYTileSource("OSM Standard", 0, 19, 256, ".png", arrayOf("https://tile.openstreetmap.org/"))
    ),
    SATELLITE(
        "Satellite", "Esri, Maxar, Earthstar Geographics, and the GIS User Community",
        // Imagery exists past the standard level only in some places. Deeper requests ask
        // the service for a 404 instead of its placeholder picture, so the map falls back
        // to the deepest level that exists.
        object : XYTileSource(
            "Esri World Imagery", 0, DEEPEST_IMAGERY_ZOOM, 256, ".jpg",
            arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
        ) {
            override fun getTileURLString(index: Long): String {
                val z = org.osmdroid.util.MapTileIndex.getZoom(index)
                val x = org.osmdroid.util.MapTileIndex.getX(index)
                val y = org.osmdroid.util.MapTileIndex.getY(index)
                return "$baseUrl$z/$y/$x" + if (z > STANDARD_IMAGERY_ZOOM) "?blankTile=false" else ""
            }
        }
    ),
    TOPO(
        "Topographic", "© OpenStreetMap contributors, SRTM · © OpenTopoMap (CC BY-SA)",
        XYTileSource("OpenTopoMap", 0, 17, 256, ".png", arrayOf("https://tile.opentopomap.org/"))
    );

    companion object {
        /** The deepest level the imagery service covers everywhere. */
        const val STANDARD_IMAGERY_ZOOM = 19
        const val DEEPEST_IMAGERY_ZOOM = 22
    }
}

