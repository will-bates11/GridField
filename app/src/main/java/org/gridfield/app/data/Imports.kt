package org.gridfield.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParser.END_DOCUMENT
import org.xmlpull.v1.XmlPullParser.END_TAG
import org.xmlpull.v1.XmlPullParser.START_TAG
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

internal fun InputStream.readBounded(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return out.toByteArray()
        require(out.size() + count <= limit) { "File or response exceeds the size limit." }
        out.write(buffer, 0, count)
    }
}

class ImportRepository(private val context: Context) {
    private val directory = File(context.filesDir, "overlays")
    private val limit = 12 * 1024 * 1024

    suspend fun list(): List<ImportedLayer> = withContext(Dispatchers.IO) {
        directory.listFiles().orEmpty().sortedBy(File::lastModified).mapNotNull { file ->
            val parts = file.name.split("__", limit = 2)
            if (parts.size != 2) return@mapNotNull null
            runCatching {
                parse(parts[0], parts[1], AtomicFile(file).openRead().use { it.readBounded(limit) })
            }.getOrNull()
        }
    }

    suspend fun add(uri: Uri): ImportedLayer = checkNotNull(add(uri) { false })

    /**
     * Stores the file as an overlay, unless [claim] recognizes its contents as
     * something else and takes them, in which case nothing is stored.
     */
    suspend fun add(uri: Uri, claim: (ByteArray) -> Boolean): ImportedLayer? = withContext(Dispatchers.IO) {
        val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Overlay"
        val contents = context.contentResolver.openInputStream(uri)?.use { it.readBounded(limit) }
            ?: error("Unable to open this file.")
        if (claim(contents)) return@withContext null
        val id = UUID.randomUUID().toString()

        val originalName = displayName.map { character ->
            if (character == '/' || character == '\\' || character.isISOControl()) '_' else character
        }.joinToString("")
        val extension = originalName.substringAfterLast('.', "").take(12)
        val name = if (originalName.length <= 100) originalName else originalName.take(85) + "." + extension
        val data = parse(id, name, contents)
        require(data.features.isNotEmpty()) { "No supported point, line, or polygon geometry was found." }
        check(directory.isDirectory || directory.mkdirs()) { "Could not create overlay storage." }
        val file = AtomicFile(File(directory, "${id}__$name"))
        val stream = file.startWrite()
        try {
            stream.write(contents)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        data
    }

    private fun parse(id: String, name: String, bytes: ByteArray): ImportedLayer {
        val features = when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
            "geojson", "json" -> {
                val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                GeoJson.features(JSONObject(text), Layer.IMPORT, name, name)
            }
            "kml" -> bytes.inputStream().use { parseKml(it, name) }
            "kmz" -> parseKml(unzipKml(bytes).inputStream(), name)
            else -> error("Choose a .kml, .kmz, .geojson, or .json file.")
        }
        require(features.size <= 3500) { "Import has more than 3,500 features. Split the file and retry." }
        val vertices = features.asSequence().flatMap { it.shapes.asSequence() }.sumOf { shape ->
            when (shape) {
                is Shape.Pin -> 1
                is Shape.Line -> shape.points.size
                is Shape.Polygon -> shape.rings.sumOf { it.size }
            }
        }
        require(vertices <= 100_000) { "Import has more than 100,000 vertices. Simplify or split the file." }
        return ImportedLayer(id, name, features)
    }

    private fun unzipKml(bytes: ByteArray): ByteArray {
        // Bound the combined uncompressed size as well as the selected KML.
        return ZipInputStream(bytes.inputStream()).use { zip ->
            var remaining = limit
            var first: ByteArray? = null
            repeat(256) {
                val entry = zip.nextEntry ?: return@use first ?: error("The KMZ contains no KML document.")
                val content = zip.readBounded(remaining)
                remaining -= content.size
                if (!entry.isDirectory && entry.name.endsWith(".kml", ignoreCase = true)) {
                    if (entry.name.equals("doc.kml", ignoreCase = true)) return@use content
                    if (first == null) first = content
                }
            }
            error("The KMZ contains too many entries.")
        }
    }

    private fun parseKml(input: InputStream, source: String): List<Feature> {
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(input, null)
        }
        val features = mutableListOf<Feature>()
        while (parser.next() != END_DOCUMENT) {
            if (parser.eventType == START_TAG && parser.name == "Placemark") {
                readPlacemark(parser, source, features.size)?.let(features::add)
            }
        }
        return features
    }

    private fun readPlacemark(parser: XmlPullParser, source: String, index: Int): Feature? {
        var name = source
        val properties = linkedMapOf<String, String>()
        val shapes = mutableListOf<Shape>()
        parser.walk {
            when (parser.name) {
                "name" -> if (parser.depth == 1 + it) name = parser.nextText().ifBlank { source }
                "description" -> if (parser.depth == 1 + it) {
                    properties["Description"] = parser.nextText().replace(Regex("<[^>]*>"), " ").trim()
                }
                "Point", "LineString", "Polygon" -> readShape(parser)?.let(shapes::add)
                "SimpleData" -> {
                    val key = parser.getAttributeValue(null, "name") ?: "Value"
                    properties[key] = parser.nextText()
                }
                "Data" -> {
                    val key = parser.getAttributeValue(null, "name") ?: "Value"
                    parser.walk { if (parser.name == "value") properties[key] = parser.nextText() }
                }
            }
        }
        return if (shapes.isEmpty()) null else Feature("$source/$index", Layer.IMPORT, source, name, properties, shapes)
    }

    private fun readShape(parser: XmlPullParser): Shape? {
        val type = parser.name
        if (type == "Polygon") {
            var exterior: List<Coordinate>? = null
            val holes = mutableListOf<List<Coordinate>>()
            parser.walk {
                if (parser.name == "outerBoundaryIs" || parser.name == "innerBoundaryIs") {
                    val outer = parser.name == "outerBoundaryIs"
                    val ring = readCoordinates(parser).let {
                        if (it.isNotEmpty() && it.first() == it.last()) it.dropLast(1) else it
                    }
                    if (ring.size >= 3) {
                        if (outer) exterior = ring else holes += ring
                    }
                }
            }
            return exterior?.let { Shape.Polygon(listOf(it) + holes) }
        }
        val points = readCoordinates(parser)
        return if (type == "Point") points.firstOrNull()?.let(Shape::Pin)
        else points.takeIf { it.size >= 2 }?.let(Shape::Line)
    }

    private fun readCoordinates(parser: XmlPullParser): List<Coordinate> {
        var points = emptyList<Coordinate>()
        parser.walk {
            if (parser.name == "coordinates") {
                points = parser.nextText().trim().split(Regex("\\s+")).mapNotNull { pair ->
                    val values = pair.split(',')
                    if (values.size < 2) null else Coordinate(values[1].toDouble(), values[0].toDouble())
                }
            }
        }
        return points
    }

    private inline fun XmlPullParser.walk(onTag: (startDepth: Int) -> Unit) {
        val startDepth = depth
        while (true) {
            when (next()) {
                END_DOCUMENT -> error("Unexpected end of KML.")
                END_TAG -> if (depth == startDepth) return
                START_TAG -> onTag(startDepth)
            }
        }
    }
}
