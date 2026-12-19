package org.gridfield.app.data

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
class MissionRepositoryTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val repo = MissionRepository(app)
    private val symbol = MissionSymbol("s1", Coordinate(34.25, -116.05), "SFGPUCA----E---", "B/1-8")
    private val line = MissionGraphic("g1", GraphicKind.LINE, listOf(Coordinate(34.2, -116.1), Coordinate(34.3, -116.0)),
        "BLUE", "GFGPGLP--------")
    private val mission = Mission("alpha-1", "Alpha", true, listOf(symbol, line))
    private val waypoint = Waypoint("w1", Coordinate(34.21, -116.07), "OP", "", WaypointSymbol.VIEWPOINT)

    private fun export(kmz: Boolean): ByteArray {
        val uri = Uri.parse("content://org.gridfield.test/mission")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(uri, output)
        runBlocking { repo.export(uri, listOf(mission), listOf(waypoint), kmz) }
        return output.toByteArray()
    }

    @Test
    fun missionsAreStoredOnePerFileAndListed() = runBlocking {
        repo.save(mission)
        repo.save(Mission("bravo-2", "Bravo", false))
        assertTrue(File(app.filesDir, "missions/alpha-1.geojson").isFile)
        assertEquals(setOf(mission, Mission("bravo-2", "Bravo", false)), repo.list().toSet())

        repo.save(mission.copy(name = "Alpha two", items = listOf(line)))
        assertEquals(listOf(line), repo.list().first { it.id == "alpha-1" }.items)

        repo.delete("alpha-1")
        assertEquals(listOf("bravo-2"), repo.list().map(Mission::id))
    }

    @Test
    fun unreadableFilesAreSkippedAndUnsafeIdsRefused() {
        File(app.filesDir, "missions").mkdirs()
        File(app.filesDir, "missions/broken.geojson").writeText("{ not json")
        runBlocking { repo.save(mission) }
        assertEquals(listOf(mission), runBlocking { repo.list() })
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.save(mission.copy(id = "../escape")) }
        }
    }

    @Test
    fun geoJsonExportReadsBackAsAPackage() {
        val bytes = export(kmz = false)
        assertEquals("FeatureCollection", JSONObject(bytes.toString(Charsets.UTF_8)).getString("type"))
        val contents = repo.parse(bytes)
        assertEquals(listOf(mission), contents?.missions)
        assertEquals(listOf(waypoint), contents?.waypoints)
    }

    @Test
    fun kmzExportHoldsKmlForOtherToolsAndThePackageForReimport() {
        val bytes = export(kmz = true)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) names += (zip.nextEntry ?: break).name
        }
        assertEquals(listOf("doc.kml", MissionRepository.PACKAGE_ENTRY), names)
        val contents = repo.parse(bytes)
        assertNotNull(contents)
        assertEquals(listOf(mission), contents!!.missions)
        assertEquals(listOf(waypoint), contents.waypoints)
    }

    @Test
    fun otherFilesAreLeftToTheOverlayImporter() {
        assertNull(repo.parse("""{"type":"FeatureCollection","features":[]}""".toByteArray()))
        assertNull(repo.parse("<kml></kml>".toByteArray()))
        assertNull(repo.parse(byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(18)))
        assertNull(repo.parse(ByteArray(0)))
    }
}
