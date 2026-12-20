package org.gridfield.app.data

import org.gridfield.app.map.MgrsCoordinates
import org.json.JSONArray
import org.json.JSONObject
import org.gridfield.app.symbology.SymbolLabels
import org.gridfield.app.symbology.TextField

internal enum class GraphicKind(val geoJsonType: String) {
    LINE("LineString"),
    ARROW("LineString"),
    FREEHAND("LineString"),
    AREA("Polygon"),
    TEXT("Point");

    val minimumPoints get() = when (this) {
        TEXT -> 1
        AREA -> 3
        else -> 2
    }

    companion object {
        fun read(name: String) = entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}

internal sealed interface MissionItem {
    val id: String
}

/** A point symbol. [sidc] is a MIL-STD-2525C symbol code. */
internal data class MissionSymbol(
    override val id: String,
    val point: Coordinate,
    val sidc: String,
    val designation: String = "",
    val higherFormation: String = "",
    val quantity: String = "",
    val additionalInfo: String = "",
    /** The standard's other text fields. Blank ones are left out. */
    val more: Map<TextField, String> = emptyMap()
) : MissionItem {
    val labels get() = SymbolLabels(designation, higherFormation, quantity, additionalInfo, more)
}

/** A drawn line, arrow, area, or text label. [sidc] names its control measure, if it has one. */
internal data class MissionGraphic(
    override val id: String,
    val kind: GraphicKind,
    val points: List<Coordinate>,
    val label: String = "",
    val sidc: String? = null,
    /** The unit on the far side of a boundary. [label] names the unit on the near side. */
    val otherLabel: String = "",
    /** Width on the ground of an axis of advance, in meters. Null draws the default width. */
    val widthMeters: Double? = null,
    /** The effective date-time group of a fire support line or area, and the end of the period if it has one. */
    val effectiveFrom: String = "",
    val effectiveTo: String = ""
) : MissionItem

internal fun MissionItem.withId(id: String): MissionItem = when (this) {
    is MissionSymbol -> copy(id = id)
    is MissionGraphic -> copy(id = id)
}

/** One diagram: a mission or course of action that is shown or hidden as a whole. */
internal data class Mission(
    val id: String,
    val name: String,
    val visible: Boolean = true,
    val items: List<MissionItem> = emptyList()
)

internal data class MissionPackage(val missions: List<Mission>, val waypoints: List<Waypoint>)

/**
 * Reads and writes missions as GeoJSON. Every feature carries the mission it
 * belongs to and the MGRS reference of its location, so a file stays usable
 * in other GeoJSON tools while keeping what GridField needs to rebuild it.
 */
internal object MissionCodec {
    const val FORMAT = "mission-package"
    const val VERSION = 1
    private const val MAX_FEATURES = 5000
    private const val MAX_POINTS = 4000
    private const val MAX_MISSIONS = 200
    /** The widths an axis of advance may be given, in meters. */
    const val MIN_WIDTH = 10.0
    const val MAX_WIDTH = 100_000.0
    /** The longest date-time group the standard allows, such as 191400ZDEC26. */
    const val DATE_TIME_LIMIT = 16

    fun encode(
        missions: List<Mission>,
        waypoints: List<Waypoint> = emptyList(),
        mgrs: (Coordinate) -> String? = { MgrsCoordinates.at(it, 10) }
    ): JSONObject {
        val features = JSONArray()
        missions.forEach { mission ->
            mission.items.forEach { item ->
                val properties = JSONObject().put("mission", mission.id).put("missionName", mission.name)
                val geometry: JSONObject
                val anchor: Coordinate
                when (item) {
                    is MissionSymbol -> {
                        anchor = item.point
                        geometry = pointGeometry(item.point)
                        properties.put("kind", "symbol").put("sidc", item.sidc)
                            .put("name", item.designation)
                            .put("designation", item.designation)
                            .put("higherFormation", item.higherFormation)
                            .put("quantity", item.quantity)
                            .put("additionalInfo", item.additionalInfo)
                        val fields = JSONObject()
                        item.more.forEach { (field, value) -> if (value.isNotBlank()) fields.put(field.key, value) }
                        if (fields.length() > 0) properties.put("fields", fields)
                    }
                    is MissionGraphic -> {
                        anchor = item.points.first()
                        geometry = when (item.kind) {
                            GraphicKind.TEXT -> pointGeometry(item.points.first())
                            GraphicKind.AREA -> JSONObject().put("type", "Polygon").put("coordinates",
                                JSONArray().put(positions(item.points + item.points.first())))
                            else -> JSONObject().put("type", "LineString").put("coordinates", positions(item.points))
                        }
                        properties.put("kind", item.kind.name.lowercase()).put("name", item.label)
                            .put("label", item.label)
                        item.sidc?.let { properties.put("sidc", it) }
                        if (item.otherLabel.isNotBlank()) properties.put("otherLabel", item.otherLabel)
                        item.widthMeters?.let { properties.put("widthMeters", it) }
                        if (item.effectiveFrom.isNotBlank()) properties.put("effectiveFrom", item.effectiveFrom)
                        if (item.effectiveTo.isNotBlank()) properties.put("effectiveTo", item.effectiveTo)
                    }
                }
                mgrs(anchor)?.let { properties.put("mgrs", it) }
                features.put(JSONObject().put("type", "Feature").put("id", item.id)
                    .put("geometry", geometry).put("properties", properties))
            }
        }
        waypoints.forEach { waypoint ->
            val properties = JSONObject().put("kind", "waypoint").put("name", waypoint.title)
                .put("notes", waypoint.notes).put("symbol", waypoint.symbol.name)
            mgrs(waypoint.point)?.let { properties.put("mgrs", it) }
            features.put(JSONObject().put("type", "Feature").put("id", waypoint.id)
                .put("geometry", pointGeometry(waypoint.point)).put("properties", properties))
        }
        val header = JSONObject().put("format", FORMAT).put("version", VERSION).put("missions",
            JSONArray().also { list ->
                missions.forEach {
                    list.put(JSONObject().put("id", it.id).put("name", it.name).put("visible", it.visible))
                }
            })
        return JSONObject().put("type", "FeatureCollection").put("gridfield", header).put("features", features)
    }

    fun isPackage(root: JSONObject) = root.optJSONObject("gridfield")?.optString("format") == FORMAT

    fun decode(root: JSONObject): MissionPackage {
        val header = requireNotNull(root.optJSONObject("gridfield")?.takeIf { it.optString("format") == FORMAT }) {
            "This file is not a GridField mission package."
        }
        require(header.optInt("version", 0) in 1..VERSION) {
            "This mission package was written by a newer version of GridField."
        }
        val declared = header.optJSONArray("missions")?.objects().orEmpty().take(MAX_MISSIONS).mapNotNull {
            val id = it.optString("id").take(80)
            if (id.isBlank()) null
            else Mission(id, it.optString("name").trim().take(60).ifBlank { "Mission" }, it.optBoolean("visible", true))
        }.toList()
        val missions = LinkedHashMap<String, Mission>()
        declared.forEach { missions[it.id] = it }
        val waypoints = mutableListOf<Waypoint>()
        val features = root.optJSONArray("features") ?: JSONArray()
        require(features.length() <= MAX_FEATURES) { "The mission package has too many features." }
        features.objects().forEachIndexed { index, feature ->
            val properties = feature.optJSONObject("properties") ?: return@forEachIndexed
            val geometry = feature.optJSONObject("geometry") ?: return@forEachIndexed
            val id = feature.optString("id").take(80).ifBlank { "item-$index" }
            val kind = properties.optString("kind")
            if (kind == "waypoint") {
                val point = readPoint(geometry) ?: return@forEachIndexed
                waypoints += Waypoint(id, point, properties.optString("name").trim().take(80),
                    properties.optString("notes").trim().take(1000), WaypointSymbol.read(properties.optString("symbol")))
                return@forEachIndexed
            }
            val item: MissionItem = if (kind == "symbol") {
                val point = readPoint(geometry) ?: return@forEachIndexed
                val sidc = properties.optString("sidc").trim().uppercase().take(15)
                if (sidc.length < 10) return@forEachIndexed
                MissionSymbol(id, point, sidc, text(properties, "designation", 21), text(properties, "higherFormation", 21),
                    text(properties, "quantity", 9), text(properties, "additionalInfo", 20),
                    properties.optJSONObject("fields")?.let { fields ->
                        TextField.entries.mapNotNull { field ->
                            text(fields, field.key, field.limit).takeIf(String::isNotEmpty)?.let { field to it }
                        }.toMap()
                    }.orEmpty())
            } else {
                val graphic = GraphicKind.read(kind) ?: return@forEachIndexed
                val points = when (graphic) {
                    GraphicKind.TEXT -> listOfNotNull(readPoint(geometry))
                    GraphicKind.AREA -> readPositions(geometry.optJSONArray("coordinates")?.optJSONArray(0))
                        .let { ring -> if (ring.size > 1 && ring.first() == ring.last()) ring.dropLast(1) else ring }
                    else -> readPositions(geometry.optJSONArray("coordinates"))
                }
                if (points.size < graphic.minimumPoints) return@forEachIndexed
                MissionGraphic(id, graphic, points, text(properties, "label", 40),
                    properties.optString("sidc").trim().uppercase().take(15).takeIf { it.length >= 10 },
                    text(properties, "otherLabel", 40),
                    properties.optDouble("widthMeters").takeIf { it in MIN_WIDTH..MAX_WIDTH },
                    text(properties, "effectiveFrom", DATE_TIME_LIMIT), text(properties, "effectiveTo", DATE_TIME_LIMIT))
            }
            val missionId = properties.optString("mission").take(80).ifBlank { declared.firstOrNull()?.id ?: "mission" }
            val mission = missions[missionId] ?: Mission(missionId,
                properties.optString("missionName").trim().take(60).ifBlank { "Mission" })
            missions[missionId] = mission.copy(items = mission.items + item)
        }
        return MissionPackage(missions.values.toList(), waypoints)
    }

    private fun text(properties: JSONObject, key: String, limit: Int) = properties.optString(key).trim().take(limit)

    private fun pointGeometry(point: Coordinate) =
        JSONObject().put("type", "Point").put("coordinates", JSONArray().put(point.lon).put(point.lat))

    private fun positions(points: List<Coordinate>) =
        JSONArray().also { array -> points.forEach { array.put(JSONArray().put(it.lon).put(it.lat)) } }

    private fun readPoint(geometry: JSONObject): Coordinate? =
        if (geometry.optString("type") == "Point") readPosition(geometry.optJSONArray("coordinates")) else null

    private fun readPositions(array: JSONArray?): List<Coordinate> {
        if (array == null) return emptyList()
        require(array.length() <= MAX_POINTS + 1) { "A drawn shape has too many points." }
        return array.arrays().mapNotNull(::readPosition).toList()
    }

    private fun readPosition(array: JSONArray?): Coordinate? {
        if (array == null || array.length() < 2) return null
        val lon = array.optDouble(0)
        val lat = array.optDouble(1)
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) Coordinate(lat, lon) else null
    }
}
