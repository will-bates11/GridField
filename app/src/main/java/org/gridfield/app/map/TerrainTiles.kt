package org.gridfield.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.gridfield.app.data.OsmTile
import org.gridfield.app.data.OsmTileStore
import org.gridfield.app.data.USER_AGENT
import org.gridfield.app.data.WaypointSymbol
import org.gridfield.app.data.readBounded
import org.gridfield.app.proto.VectorTile
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

internal class TerrainTiles(context: Context) {
    private val app = context.applicationContext
    private val density = 2f
    private val streetTiles = OsmTileStore(app)
    private val gridRenderer by lazy { createMgrsRenderer() }
    private val pngs = object : LruCache<String, ByteArray>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private val imageryGaps = TileGaps()
    private val imageryFound = TileGaps()
    private val imageryLocks = Array(16) { Any() }
    @Volatile var offline = false

    fun intercept(request: WebResourceRequest): WebResourceResponse {
        val uri = request.url
        if (request.method != "GET" || uri.scheme != "https" || uri.host != HOST || uri.port != -1) {
            return missing()
        }
        val parts = uri.pathSegments
        if (parts.firstOrNull() != "terrain" || parts.any { !SAFE_SEGMENT.matches(it) }) return missing()

        return try {
            when {
                parts.size == 2 && parts[1] in STATIC_FILES -> {
                    val type = when (parts[1].substringAfterLast('.')) {
                        "js" -> "application/javascript"
                        "css" -> "text/css"
                        else -> "text/html"
                    }
                    response(type, app.assets.open(parts.joinToString("/")), "UTF-8")
                }
                parts.size == 6 && parts[1] == "sample" && parts[2] in SAMPLE_TYPES -> {
                    val tile = tile(parts) ?: return missing()
                    val suffix = if (parts[2] == "dem") ".png" else ".jpg"
                    if (tile.z !in 5..12 || !parts[5].endsWith(suffix)) return missing()
                    val type = if (suffix == ".png") "image/png" else "image/jpeg"
                    response(type, app.assets.open(parts.joinToString("/")))
                }
                parts.size == 3 && parts[1] == "icons" -> {
                    val name = parts[2].removeSuffix(".png")
                    val symbol = WaypointSymbol.entries.firstOrNull { it.name == name } ?: return missing()
                    png("icon/$name") {
                        val drawable = WaypointIcon(symbol, density)
                        Bitmap.createBitmap(drawable.intrinsicWidth, drawable.intrinsicHeight, Bitmap.Config.ARGB_8888)
                            .also { bitmap ->
                                drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                                drawable.draw(Canvas(bitmap))
                            }
                    }
                }
                parts.size == 6 && parts[1] == "tiles" -> {
                    val tile = tile(parts) ?: return missing()
                    when (val layer = parts[2]) {
                        "grid" -> png("grid/${tile.z}/${tile.x}/${tile.y}") {
                            synchronized(gridRenderer) {
                                gridRenderer.drawTile(tile.x, tile.y, tile.z)
                            }
                        }
                        "street-vector" -> streetTile(tile)
                        "dem" -> download("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/${tile.z}/${tile.x}/${tile.y}.png")
                        "satellite" -> if (tile.z > BaseMap.SATELLITE.source.maximumZoomLevel) deepImagery(tile)
                            else download(imageryUrl(tile))
                        "street", "topo" -> {
                            val base = BaseMap.valueOf(layer.uppercase(java.util.Locale.ROOT))
                            if (tile.z > base.source.maximumZoomLevel) return missing()
                            download(base.source.getTileURLString(MapTileIndex.getTileIndex(tile.z, tile.x, tile.y)))
                        }
                        else -> missing()
                    }
                }
                else -> missing()
            }
        } catch (_: Exception) {
            missing()
        }
    }

    private fun streetTile(tile: Tile): WebResourceResponse {
        if (tile.z !in 0..STREET_SOURCE_ZOOM) return missing()
        val payload = streetTiles.blockingTile(OsmTile(tile.z, tile.x, tile.y), offline) ?: return missing()
        val parsed = VectorTile.Tile.parseFrom(payload.bytes)
        // Paint a clean background only for a vector tile we have. Missing
        // tiles leave the raster basemap visible underneath.
        val data = parsed.toBuilder().addLayers(streetCoverage).build().toByteArray()
        return response("application/vnd.mapbox-vector-tile", data.inputStream())
    }

    private fun imageryUrl(tile: Tile) =
        BaseMap.SATELLITE.source.getTileURLString(MapTileIndex.getTileIndex(tile.z, tile.x, tile.y))

    /**
     * Imagery past the standard pyramid exists only in some places. The service
     * is asked to answer 404 instead of a placeholder picture where it has none,
     * and the map then keeps the deepest level that does exist.
     */
    private fun deepImagery(tile: Tile): WebResourceResponse {
        val first = BaseMap.SATELLITE.source.maximumZoomLevel + 1
        // Settle the shallowest levels first: one answer there covers every tile below it.
        for (z in first..tile.z) {
            val shift = tile.z - z
            val step = Tile(z, tile.x shr shift, tile.y shr shift)
            if (imageryGaps.covers(step.z, step.x, step.y, first)) return missing()
            if (z < tile.z && imageryFound.covers(step.z, step.x, step.y, step.z)) continue
            val result = synchronized(imageryLocks[(step.x * 31 + step.y) and 15]) {
                if (imageryGaps.covers(step.z, step.x, step.y, first)) Fetched.Absent
                else load("${imageryUrl(step)}?blankTile=false")
            }
            when (result) {
                is Fetched.Data -> {
                    imageryFound.mark(step.z, step.x, step.y)
                    if (z == tile.z) return response(result.type, result.bytes.inputStream())
                }
                Fetched.Absent -> {
                    imageryGaps.mark(step.z, step.x, step.y)
                    return missing()
                }
                Fetched.Failed -> return missing()
            }
        }
        return missing()
    }

    private fun download(url: String): WebResourceResponse {
        val result = load(url) as? Fetched.Data ?: return missing()
        return response(result.type, result.bytes.inputStream())
    }

    private fun load(url: String): Fetched {
        if (offline) return request(url, true)
        val live = request(url, false)
        return if (live == Fetched.Failed) request(url, true) else live
    }

    private fun request(url: String, cached: Boolean): Fetched {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        if (cached) request.cacheControl(CacheControl.FORCE_CACHE)
        return runCatching {
            terrainClient(app).newCall(request.build()).execute().use { reply ->
                val type = reply.header("Content-Type")?.substringBefore(';')
                when {
                    reply.code == 404 -> Fetched.Absent
                    !reply.isSuccessful || type !in IMAGE_TYPES -> Fetched.Failed
                    else -> Fetched.Data(requireNotNull(type), reply.body.byteStream().readBounded(2 * 1024 * 1024))
                }
            }
        }.getOrDefault(Fetched.Failed)
    }

    private sealed interface Fetched {
        class Data(val type: String, val bytes: ByteArray) : Fetched
        data object Absent : Fetched
        data object Failed : Fetched
    }

    private fun png(key: String, render: () -> Bitmap?): WebResourceResponse {
        val bytes = pngs.get(key) ?: run {
            val bitmap = render() ?: return missing()
            val out = ByteArrayOutputStream()
            try {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray().also { pngs.put(key, it) }
            } finally {
                bitmap.recycle()
            }
        }
        return response("image/png", bytes.inputStream())
    }

    private fun tile(parts: List<String>): Tile? {
        val z = parts[3].toIntOrNull()?.takeIf { it in 0..22 } ?: return null
        val x = parts[4].toIntOrNull() ?: return null
        val y = parts[5].substringBefore('.').toIntOrNull() ?: return null
        val extent = 1 shl z
        if (x !in 0 until extent || y !in 0 until extent) return null
        return Tile(z, x, y)
    }

    private fun response(type: String, data: InputStream, charset: String? = null) =
        WebResourceResponse(type, charset, 200, "OK", mapOf("Cache-Control" to "no-store"), data)

    private fun missing() = WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
        mapOf("Cache-Control" to "no-store"), ByteArray(0).inputStream())

    private data class Tile(val z: Int, val x: Int, val y: Int)

    companion object {
        const val HOST = "terrain.gridfield.local"
        const val START = "https://$HOST/terrain/index.html"
        private val SAFE_SEGMENT = Regex("[a-zA-Z0-9_-]+(?:\\.[a-zA-Z0-9_-]+)?")
        private val SAMPLE_TYPES = setOf("imagery", "dem")
        private val IMAGE_TYPES = setOf("image/png", "image/jpeg", "image/webp")

        private val STATIC_FILES = setOf("index.html", "maplibre-gl.js", "maplibre-gl.css", "terrain.css", "terrain.js", "street-style.js")
        private val streetCoverage: VectorTile.Tile.Layer by lazy {
            VectorTile.Tile.Layer.newBuilder().setName("gridfield_coverage").setVersion(2).setExtent(4096)
                .addFeatures(VectorTile.Tile.Feature.newBuilder().setType(VectorTile.Tile.GeomType.POLYGON)
                    // MoveTo, three LineTo vertices and ClosePath in the vector tile command stream.
                    .addAllGeometry(listOf(9, 0, 0, 26, 8192, 0, 0, 8192, 8191, 0, 15)))
                .build()
        }
        private var cachedClient: OkHttpClient? = null

        @Synchronized
        private fun terrainClient(context: Context) = cachedClient ?: OkHttpClient.Builder()
            .cache(Cache(File(context.filesDir, "terrain-tile-cache"), 100L * 1024L * 1024L))
            .connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS)
            .build().also { cachedClient = it }
    }
}
