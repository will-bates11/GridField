package org.gridfield.app.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class MapRepository internal constructor(private val context: Context, private val client: OkHttpClient) {
    constructor(context: Context) : this(
        context,
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(24, TimeUnit.SECONDS).build()
    )

    private val vectors = OsmVectorRepository(context)
    private val cacheDir = File(context.filesDir, "map-query-cache")
    private val sources: List<ParcelSource> by lazy {
        context.assets.open("parcel_sources.json").bufferedReader().use {
            JSONArray(it.readText()).objects().map(ParcelSource::fromJson).toList()
        }
    }

    suspend fun parcels(areas: List<Area>, zoom: Double, offline: Boolean): LayerResult =
        withContext(Dispatchers.IO) {
            if (zoom < 15.0) return@withContext LayerResult(notes = listOf("Zoom in for parcels"))
            val requests = areas.flatMap { view ->
                sources.mapNotNull { source ->
                    val visible = view.intersection(source.bounds) ?: return@mapNotNull null
                    val query = view.snapped(0.003).intersection(source.bounds) ?: return@mapNotNull null
                    Triple(source, visible, query)
                }
            }
            if (requests.isEmpty()) return@withContext LayerResult(notes = listOf("No parcel service for this view"))
            val results = coroutineScope {
                requests.map { (source, view, query) -> async { parcelSource(source, view, query, offline) } }.awaitAll()
            }
            val features = results.flatMap { it.features }.distinctBy(Feature::id)
            val notes = results.flatMap { it.notes }.distinct().toMutableList()
            if (features.isEmpty() && notes.isEmpty()) notes += "No parcels in this view"
            LayerResult(features, notes)
        }

    private suspend fun parcelSource(source: ParcelSource, visible: Area, query: Area, offline: Boolean): LayerResult {
        val key = "parcel-${source.id}"
        return try {
            val result = cached(key, visible, query, offline) {
                val all = JSONArray()
                for (offset in 0 until PARCEL_LIMIT step PARCEL_PAGE) {
                    // Intersect the Web Mercator viewport expressed in EPSG:4326. A stable
                    // object-ID sort prevents skipped or duplicated rows across ArcGIS pages.
                    val url = "${source.url}/query".toHttpUrl().newBuilder()
                    val params = mapOf(
                        "f" to "geojson", "where" to "1=1", "returnGeometry" to "true",
                        "geometryType" to "esriGeometryEnvelope", "geometry" to query.arcEnvelope(),
                        "inSR" to "4326", "outSR" to "4326", "geometryPrecision" to "6",
                        "spatialRel" to "esriSpatialRelIntersects",
                        "outFields" to (source.fields.values + source.objectId).distinct().joinToString(","),
                        "resultOffset" to offset.toString(), "resultRecordCount" to PARCEL_PAGE.toString(),
                        "orderByFields" to source.objectId
                    )
                    params.forEach { (key, value) -> url.addQueryParameter(key, value) }
                    val page = requestJson(Request.Builder().url(url.build()).build())
                    val features = page.optJSONArray("features")
                        ?: throw IOException(page.optJSONObject("error")?.optString("message") ?: "Invalid parcel data")
                    features.objects().forEach { feature ->
                        if (!feature.has("id")) {
                            feature.put("id", feature.optJSONObject("properties")?.optString(source.objectId).orEmpty())
                        }
                        all.put(feature)
                    }
                    if (features.length() < PARCEL_PAGE && !page.optBoolean("exceededTransferLimit")) break
                }
                JSONObject().put("type", "FeatureCollection").put("features", all)
            }
            val features = GeoJson.features(
                result.json, Layer.PARCEL, source.name, "Parcel", source::displayFields, parcelLabels = true
            )
            val notes = buildList {
                if (result.stale) add("Cached parcels · ${source.name}")
                if (features.size >= PARCEL_LIMIT) add("Parcel limit reached · zoom in")
            }
            LayerResult(features, notes)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            LayerResult(notes = listOf(if (offline) "No cached parcels · ${source.name}" else "${source.name} unavailable"))
        }
    }

    suspend fun osm(areas: List<Area>, zoom: Double, layers: Set<Layer>, offline: Boolean): LayerResult =
        vectors.load(areas, zoom, layers, offline)

    private data class CachedResult(val json: JSONObject, val stale: Boolean)

    private suspend fun cached(
        key: String,
        visible: Area,
        query: Area,
        offline: Boolean,
        fetch: suspend () -> JSONObject
    ): CachedResult {
        val prefix = "${key}__"
        val file = File(cacheDir, prefix + query.arcEnvelope() + ".json")
        // Filename bounds make it possible to reuse a cached, slightly wider request
        // after a small pan. Old data is only used when offline or if a provider fails.
        val entries = cacheDir.listFiles { _, name -> name.startsWith(prefix) && name.endsWith(".json") }.orEmpty()
            .mapNotNull { candidate ->
                val area = runCatching {
                    val v = candidate.name.removePrefix(prefix).removeSuffix(".json").split(',').map(String::toDouble)
                    Area(v[0], v[1], v[2], v[3])
                }.getOrNull()
                candidate.takeIf { area?.contains(visible) == true }
            }.sortedByDescending(File::lastModified)
        fun lookup(fresh: Boolean): CachedResult? = entries.firstNotNullOfOrNull { candidate ->
            if (fresh && System.currentTimeMillis() - candidate.lastModified() > CACHE_TTL) return@firstNotNullOfOrNull null
            runCatching {
                CachedResult(readArea(candidate), !fresh)
            }.getOrNull()
        }

        if (offline) return lookup(false) ?: throw IOException("No area cache")
        lookup(true)?.let { return it }
        return try {
            val result = fetch()
            runCatching { saveArea(file, result) }
            CachedResult(result, false)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            lookup(false) ?: throw error
        }
    }

    @Synchronized
    private fun readArea(file: File): JSONObject =
        AtomicFile(file).openRead().use { JSONObject(it.readBounded(MAX_RESPONSE).toString(Charsets.UTF_8)) }

    @Synchronized
    private fun saveArea(file: File, content: JSONObject) {
        val bytes = content.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_RESPONSE || !(cacheDir.isDirectory || cacheDir.mkdirs())) return
        val atomicFile = AtomicFile(file)
        val out = atomicFile.startWrite()
        try {
            out.write(bytes)
            atomicFile.finishWrite(out)
        } catch (error: Exception) {
            atomicFile.failWrite(out)
            throw error
        }
        var diskBytes = 0L
        cacheDir.listFiles { _, name -> name.endsWith(".json") }.orEmpty()
            .sortedByDescending(File::lastModified).forEach {
                diskBytes += it.length()
                if (diskBytes > CACHE_BYTES) AtomicFile(it).delete()
            }
    }

    private suspend fun requestJson(request: Request): JSONObject = suspendCancellableCoroutine { continuation ->
        val clientRequest = request.newBuilder().header("User-Agent", USER_AGENT).build()
        client.newCall(clientRequest).readAsync(continuation) { response ->
            val bytes = response.body?.byteStream()?.readBounded(MAX_RESPONSE) ?: throw IOException("Empty response")
            JSONObject(bytes.toString(Charsets.UTF_8))
        }
    }

    private data class ParcelSource(
        val id: String,
        val name: String,
        val url: String,
        val bounds: Area,
        val objectId: String,
        val fields: Map<String, String>,
        val lotSizeFields: List<String>
    ) {
        fun displayFields(properties: JSONObject): Map<String, String> {
            val lookup = properties.attributes().mapKeys { it.key.lowercase(Locale.ROOT) }
            fun get(field: String) = lookup[field.lowercase(Locale.ROOT)]?.trim()?.takeIf { it.isNotEmpty() }
            return buildMap {
                fields.forEach { (label, field) -> get(field)?.let { put(label, it) } }
                // MassGIS sizes can be square feet or acres. Only convert known units.
                if (lotSizeFields.size == 2) {
                    val size = get(lotSizeFields[0])?.toDoubleOrNull()
                    val acres = when (get(lotSizeFields[1])?.lowercase(Locale.ROOT)) {
                        "acre", "acres", "ac", "a" -> size
                        "s", "sf", "sqft", "sq ft", "square feet" -> size?.div(43560)
                        else -> null
                    }
                    acres?.let { put("Acres", String.format(Locale.ROOT, "%.3f", it)) }
                }
            }
        }

        companion object {
            fun fromJson(json: JSONObject): ParcelSource {
                val units = json.optJSONArray("lotSizeFields")
                return ParcelSource(
                    json.getString("id"), json.getString("name"), json.getString("url").trimEnd('/'),
                    Area.fromJson(json.getJSONArray("bounds")), json.getString("objectId"),
                    json.getJSONObject("fields").attributes(),
                    if (units == null) emptyList() else (0 until units.length()).map(units::getString)
                )
            }
        }
    }

    private companion object {
        const val PARCEL_PAGE = 200
        const val PARCEL_LIMIT = 600
        const val MAX_RESPONSE = 8 * 1024 * 1024
        const val CACHE_BYTES = 48L * 1024 * 1024
        const val CACHE_TTL = 12 * 60 * 1000L
    }
}
