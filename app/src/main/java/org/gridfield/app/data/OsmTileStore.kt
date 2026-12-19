package org.gridfield.app.data

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class OsmTileStore(context: Context) {
    private val client = sharedClient(context.applicationContext)

    suspend fun tile(tile: OsmTile, offline: Boolean): OsmTilePayload? {
        return load(tile, offline) { request ->
            suspendCancellableCoroutine { continuation ->
                client.newCall(request).readAsync(continuation, ::read)
            }
        }
    }

    // WebView calls its tile interceptor on a worker thread.
    fun blockingTile(tile: OsmTile, offline: Boolean): OsmTilePayload? {
        for (request in requests(tile, offline)) {
            val payload = runCatching { client.newCall(request).execute().use(::read) }.getOrNull()
            if (payload != null) return payload
        }
        return null
    }

    private suspend inline fun load(
        tile: OsmTile,
        offline: Boolean,
        fetch: (Request) -> OsmTilePayload
    ): OsmTilePayload? {
        for (request in requests(tile, offline)) {
            try {
                return fetch(request)
            } catch (_: IOException) {
                // Try the other provider or a previously cached response.
            }
        }
        return null
    }

    private fun requests(tile: OsmTile, offline: Boolean): List<Request> {
        val path = "${tile.z}/${tile.x}/${tile.y}"
        val providers = listOf(
            "https://vector.openstreetmap.org/shortbread_v1/$path.mvt",
            "https://tiles.versatiles.org/tiles/osm/$path"
        )
        val modes = if (offline) listOf(true) else listOf(false, true)
        return modes.flatMap { cacheOnly ->
            providers.map { url ->
                Request.Builder().url(url)
                    .header("User-Agent", USER_AGENT)
                    .apply { if (cacheOnly) cacheControl(CacheControl.FORCE_CACHE) }
                    .build()
            }
        }
    }

    private fun read(response: Response): OsmTilePayload {
        if (!response.isSuccessful) throw IOException("Vector tile returned HTTP ${response.code}")
        val body = response.body ?: throw IOException("Empty vector tile response")
        val type = body.contentType()
        if (type?.type == "text" || type?.subtype == "json") throw IOException("Unexpected vector tile format")
        val bytes = try {
            body.byteStream().readBounded(3 * 1024 * 1024)
        } catch (failure: IllegalArgumentException) {
            throw IOException("Vector tile is too large", failure)
        }
        return OsmTilePayload(bytes, response.request.cacheControl.onlyIfCached)
    }

    companion object {
        private var shared: OkHttpClient? = null

        @Synchronized
        private fun sharedClient(context: Context): OkHttpClient = shared ?: OkHttpClient.Builder()
            .cache(Cache(File(context.filesDir, "osm-vector-cache"), 78L * 1024 * 1024))
            .connectTimeout(5, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS)
            .build()
            .also { shared = it }
    }
}

internal data class OsmTilePayload(val bytes: ByteArray, val cached: Boolean)
