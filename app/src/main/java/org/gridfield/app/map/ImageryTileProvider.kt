package org.gridfield.app.map

import android.content.Context
import android.graphics.drawable.Drawable
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.gridfield.app.data.USER_AGENT
import org.gridfield.app.data.readBounded
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.IFilesystemCache
import org.osmdroid.tileprovider.modules.INetworkAvailablityCheck
import org.osmdroid.tileprovider.modules.MapTileDownloader
import org.osmdroid.tileprovider.modules.TileDownloader
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import java.util.concurrent.TimeUnit

/** The standard 2D tile provider, with deep satellite tiles routed through the shared gap memory. */
internal class ImageryTileProvider(context: Context, source: ITileSource) : MapTileProviderBasic(context, source) {
    override fun createDownloaderProvider(check: INetworkAvailablityCheck?, source: ITileSource?): MapTileDownloader =
        super.createDownloaderProvider(check, source).apply { setTileDownloader(DeepImageryDownloader()) }
}

/**
 * The stock downloader cannot tell a missing tile from a failed request, so deep
 * satellite tiles are requested here, where a 404 can be remembered.
 */
internal class DeepImageryDownloader(private val imagery: DeepImagery = DeepImagery.shared) : TileDownloader() {
    override fun downloadTile(
        index: Long, redirects: Int, url: String?, cache: IFilesystemCache?, source: OnlineTileSourceBase?
    ): Drawable? {
        val z = MapTileIndex.getZoom(index)
        if (url == null || source !== BaseMap.SATELLITE.source || z <= BaseMap.STANDARD_IMAGERY_ZOOM) {
            return super.downloadTile(index, redirects, url, cache, source)
        }
        val x = MapTileIndex.getX(index)
        val y = MapTileIndex.getY(index)
        val reachable = imagery.reachable(z, x, y) { pz, px, py ->
            // Only the status matters for an ancestor, so its picture is not read.
            request(source.getTileURLString(MapTileIndex.getTileIndex(pz, px, py))) { }.probe
        }
        if (!reachable) return null
        val reply = request(url) { it.body.byteStream().readBounded(2 * 1024 * 1024) to
            computeExpirationTime(it.header("Expires"), it.header("Cache-Control"), System.currentTimeMillis()) }
        if (reply.probe != DeepImagery.Probe.FAILED) imagery.record(z, x, y, reply.probe == DeepImagery.Probe.FOUND)
        val (bytes, expires) = reply.value ?: return null
        val drawable = source.getDrawable(bytes.inputStream()) ?: return null
        cache?.saveFile(source, index, bytes.inputStream(), expires)
        return drawable
    }

    private class Reply<T>(val probe: DeepImagery.Probe, val value: T? = null)

    private fun <T> request(url: String, read: (Response) -> T): Reply<T> = runCatching {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { reply ->
            when {
                reply.code == 404 -> Reply(DeepImagery.Probe.ABSENT)
                reply.isSuccessful -> Reply(DeepImagery.Probe.FOUND, read(reply))
                else -> Reply(DeepImagery.Probe.FAILED)
            }
        }
    }.getOrElse { Reply(DeepImagery.Probe.FAILED) }

    private companion object {
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
        }
    }
}
