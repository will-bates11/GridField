package org.gridfield.app.data

import android.app.Application
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Exercises parcel queries against the bundled MassGIS source definition, with
 * canned provider responses in place of the network.
 */
@RunWith(RobolectricTestRunner::class)
class MapRepositoryTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val requests = CopyOnWriteArrayList<Request>()
    @Volatile private var respond: (Request) -> String = { page(1) }
    private val repo = MapRepository(app, OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        requests += request
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(respond(request).toResponseBody("application/geo+json".toMediaType())).build()
    }.build())

    private val boston = Area(-71.0700, 42.3550, -71.0690, 42.3560)
    private val cacheDir = File(app.filesDir, "map-query-cache")

    private fun parcel(id: Int) = """
        {"type":"Feature","id":$id,"properties":{"OBJECTID":$id,"MAP_PAR_ID":"P-$id","OWNER1":"Owner $id",
          "LOT_SIZE":43560,"LOT_UNITS":"SF","SITE_ADDR":" ","USE_DESC":null},
         "geometry":{"type":"Polygon","coordinates":[[[-71.0699,42.3551],[-71.0691,42.3551],[-71.0691,42.3559],[-71.0699,42.3551]]]}}
    """

    private fun page(count: Int, first: Int = 1, more: Boolean = false) =
        """{"type":"FeatureCollection","exceededTransferLimit":$more,"features":[""" +
            (first until first + count).joinToString(",", transform = ::parcel) + "]}"

    private fun parcels(view: Area = boston, zoom: Double = 16.0, offline: Boolean = false) =
        runBlocking { repo.parcels(listOf(view), zoom, offline) }

    private fun expireCache() = cacheDir.listFiles().orEmpty().forEach {
        assertTrue(it.setLastModified(System.currentTimeMillis() - 60 * 60 * 1000L))
    }

    @Test
    fun asksToZoomInBelowTheParcelZoom() {
        val result = parcels(zoom = 14.9)
        assertEquals(LayerResult(notes = listOf("Zoom in for parcels")), result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun reportsViewsOutsideEveryParcelSource() {
        val result = parcels(view = Area(2.29, 48.85, 2.30, 48.86))
        assertEquals(LayerResult(notes = listOf("No parcel service for this view")), result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun mapsProviderFieldsToDisplayAttributes() {
        val result = parcels()
        val feature = result.features.single()
        assertTrue(result.notes.isEmpty())
        assertEquals("Parcel P-1", feature.title)
        assertEquals("MassGIS", feature.source)
        assertEquals(Layer.PARCEL, feature.layer)
        // Blank and null provider fields are omitted, and square feet become acres.
        assertEquals(mapOf("APN" to "P-1", "Owner" to "Owner 1", "Lot size" to "43560", "Lot size units" to "SF",
            "Acres" to "1.000"), feature.attributes)
    }

    @Test
    fun queriesTheSnappedViewOverHttps() {
        parcels()
        val url = requests.single().url
        assertTrue(url.isHttps)
        assertTrue(url.encodedPath.endsWith("/FeatureServer/0/query"))
        assertEquals("geojson", url.queryParameter("f"))
        assertEquals("OBJECTID", url.queryParameter("orderByFields"))
        assertEquals("0", url.queryParameter("resultOffset"))
        val box = url.queryParameter("geometry")!!.split(',').map(String::toDouble)
        assertTrue(Area(box[0], box[1], box[2], box[3]).contains(boston))
        assertTrue(requests.single().header("User-Agent")!!.startsWith("GridField/"))
    }

    @Test
    fun reportsWhenNoParcelsAreReturned() {
        respond = { page(0) }
        assertEquals(LayerResult(notes = listOf("No parcels in this view")), parcels())
    }

    @Test
    fun followsPagesUntilAShortPage() {
        respond = { request ->
            when (request.url.queryParameter("resultOffset")) {
                "0" -> page(200)
                else -> page(5, first = 201)
            }
        }
        val result = parcels()
        assertEquals(205, result.features.size)
        assertEquals(listOf("0", "200"), requests.map { it.url.queryParameter("resultOffset") })
        assertTrue(result.notes.isEmpty())
    }

    @Test
    fun stopsAtTheParcelLimit() {
        respond = { request -> page(200, first = request.url.queryParameter("resultOffset")!!.toInt() + 1) }
        val result = parcels()
        assertEquals(600, result.features.size)
        assertEquals(3, requests.size)
        assertEquals(listOf("Parcel limit reached · zoom in"), result.notes)
    }

    @Test
    fun reusesAFreshCachedAreaAfterASmallPan() {
        parcels()
        val nearby = Area(boston.west + 0.0002, boston.south + 0.0002, boston.east + 0.0002, boston.north + 0.0002)
        val result = parcels(view = nearby)
        assertEquals(1, requests.size)
        assertEquals(1, result.features.size)
        assertTrue(result.notes.isEmpty())
    }

    @Test
    fun refetchesOnceTheCachedAreaExpires() {
        parcels()
        expireCache()
        respond = { page(2) }
        val result = parcels()
        assertEquals(2, requests.size)
        assertEquals(2, result.features.size)
    }

    @Test
    fun fallsBackToExpiredCacheWhenTheProviderFails() {
        parcels()
        expireCache()
        respond = { throw IOException("connection reset") }
        val result = parcels()
        assertEquals(1, result.features.size)
        assertEquals(listOf("Cached parcels · MassGIS"), result.notes)
    }

    @Test
    fun reportsAnUnavailableProviderWithoutCache() {
        respond = { throw IOException("connection reset") }
        assertEquals(LayerResult(notes = listOf("MassGIS unavailable")), parcels())
    }

    @Test
    fun treatsProviderErrorDocumentsAndMalformedBodiesAsUnavailable() {
        respond = { """{"error":{"code":400,"message":"Invalid query"}}""" }
        assertEquals(LayerResult(notes = listOf("MassGIS unavailable")), parcels())
        respond = { "<html>Service temporarily unavailable</html>" }
        assertEquals(LayerResult(notes = listOf("MassGIS unavailable")), parcels())
        assertTrue(cacheDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun offlineModeServesCachedAreasWithoutTheNetwork() {
        parcels()
        expireCache()
        val result = parcels(offline = true)
        assertEquals(1, requests.size)
        assertEquals(1, result.features.size)
        assertEquals(listOf("Cached parcels · MassGIS"), result.notes)
    }

    @Test
    fun offlineModeReportsUncachedAreas() {
        val result = parcels(offline = true)
        assertEquals(LayerResult(notes = listOf("No cached parcels · MassGIS")), result)
        assertTrue(requests.isEmpty())
    }
}
