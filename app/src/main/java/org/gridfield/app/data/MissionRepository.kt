package org.gridfield.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Stores each mission as its own GeoJSON file under the app's private files. */
internal class MissionRepository(private val context: Context) {
    private val directory = File(context.filesDir, "missions")
    private val limit = 12 * 1024 * 1024

    suspend fun list(): List<Mission> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty().filter { it.name.endsWith(".geojson") }.sortedBy(File::lastModified)
            .mapNotNull { file ->
                runCatching {
                    val bytes = file.inputStream().use { it.readBounded(limit) }
                    MissionCodec.decode(JSONObject(bytes.toString(Charsets.UTF_8))).missions.firstOrNull()
                }.getOrNull()
            }
    }

    suspend fun save(mission: Mission): Unit = withContext(Dispatchers.IO) {
        check(directory.isDirectory || directory.mkdirs()) { "Could not create mission storage." }
        val target = fileFor(mission.id)
        // Written beside the target and moved over it, so a crash never leaves half a mission.
        val pending = File(directory, target.name + ".tmp")
        try {
            FileOutputStream(pending).use { stream ->
                stream.write(MissionCodec.encode(listOf(mission)).toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE)
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            pending.delete()
        }
    }

    suspend fun delete(id: String): Unit = withContext(Dispatchers.IO) {
        fileFor(id).delete()
    }

    /** Writes the missions and waypoints as one GeoJSON file, or as a KMZ that also embeds it. */
    suspend fun export(uri: Uri, missions: List<Mission>, waypoints: List<Waypoint>, kmz: Boolean): Unit =
        withContext(Dispatchers.IO) {
            val document = MissionCodec.encode(missions, waypoints).toString(2).toByteArray(Charsets.UTF_8)
            val bytes = if (kmz) {
                ByteArrayOutputStream().also { buffer ->
                    ZipOutputStream(buffer).use { zip ->
                        zip.putNextEntry(ZipEntry("doc.kml"))
                        zip.write(MissionKml.write(missions, waypoints).toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                        zip.putNextEntry(ZipEntry(PACKAGE_ENTRY))
                        zip.write(document)
                        zip.closeEntry()
                    }
                }.toByteArray()
            } else document
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("Unable to open the export file.")
            output.use { it.write(bytes) }
        }

    /** Returns the package in a file's bytes, or null when the file is some other GeoJSON, KML, or KMZ. */
    fun parse(bytes: ByteArray): MissionPackage? {
        val json = if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var found: ByteArray? = null
                var entries = 0
                while (found == null) {
                    val entry = zip.nextEntry ?: break
                    require(++entries <= 200) { "The archive has too many entries." }
                    if (!entry.isDirectory && entry.name == PACKAGE_ENTRY) found = zip.readBounded(limit)
                }
                found
            } ?: return null
        } else bytes
        val text = json.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        if (!text.startsWith("{")) return null
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        return if (MissionCodec.isPackage(root)) MissionCodec.decode(root) else null
    }

    private fun fileFor(id: String): File {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "Invalid mission id." }
        return File(directory, "$id.geojson")
    }

    companion object {
        const val PACKAGE_ENTRY = "gridfield-mission.geojson"
        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** Writes missions as plain KML so other map tools can show the diagram. */
internal object MissionKml {
    fun write(missions: List<Mission>, waypoints: List<Waypoint>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document><name>GridField mission package</name>\n")
        missions.forEach { mission ->
            append("<Folder><name>").append(escape(mission.name)).append("</name>\n")
            mission.items.forEach { item ->
                when (item) {
                    is MissionSymbol -> placemark(item.designation.ifBlank { item.sidc }, "Symbol ${item.sidc}",
                        "<Point><coordinates>${position(item.point)}</coordinates></Point>")
                    is MissionGraphic -> {
                        val coordinates = item.points.joinToString(" ", transform = ::position)
                        val geometry = when (item.kind) {
                            GraphicKind.TEXT -> "<Point><coordinates>$coordinates</coordinates></Point>"
                            GraphicKind.AREA -> "<Polygon><outerBoundaryIs><LinearRing><coordinates>$coordinates " +
                                "${position(item.points.first())}</coordinates></LinearRing></outerBoundaryIs></Polygon>"
                            else -> "<LineString><coordinates>$coordinates</coordinates></LineString>"
                        }
                        placemark(item.label.ifBlank { item.kind.name.lowercase() }, item.sidc.orEmpty(), geometry)
                    }
                }
            }
            append("</Folder>\n")
        }
        if (waypoints.isNotEmpty()) {
            append("<Folder><name>Waypoints</name>\n")
            waypoints.forEach {
                placemark(it.title, it.notes, "<Point><coordinates>${position(it.point)}</coordinates></Point>")
            }
            append("</Folder>\n")
        }
        append("</Document></kml>\n")
    }

    private fun StringBuilder.placemark(name: String, description: String, geometry: String) {
        append("<Placemark><name>").append(escape(name)).append("</name>")
        if (description.isNotBlank()) append("<description>").append(escape(description)).append("</description>")
        append(geometry).append("</Placemark>\n")
    }

    private fun position(point: Coordinate) = "${point.lon},${point.lat},0"

    private fun escape(text: String) = text.filter { it == '\n' || it == '\t' || !it.isISOControl() }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
