package org.gridfield.app.data

import org.gridfield.app.symbology.TextField
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionCodecTest {
    private val platoon = MissionSymbol("s1", Coordinate(50.1, 8.6), "SFGPUCI----D---", "1/A", "2-7 IN", "", "")
    private val tanks = MissionSymbol("s2", Coordinate(50.14, 8.7), "SHGPUCA----E---", quantity = "10", additionalInfo = "T-90")
    private val phaseLine = MissionGraphic("g1", GraphicKind.LINE, listOf(Coordinate(50.11, 8.5), Coordinate(50.11, 8.8)),
        "RED", "GFGPGLP--------")
    private val objective = MissionGraphic("g2", GraphicKind.AREA,
        listOf(Coordinate(50.13, 8.68), Coordinate(50.15, 8.68), Coordinate(50.15, 8.72)), "IRON", "GFGAOAO--------")
    private val attack = MissionGraphic("g3", GraphicKind.ARROW, listOf(Coordinate(50.1, 8.6), Coordinate(50.13, 8.69)),
        sidc = "GFGPOLAGM------")
    private val sketch = MissionGraphic("g4", GraphicKind.FREEHAND,
        listOf(Coordinate(50.1, 8.6), Coordinate(50.101, 8.602), Coordinate(50.102, 8.601)))
    private val note = MissionGraphic("g5", GraphicKind.TEXT, listOf(Coordinate(50.12, 8.65)), "H-HOUR 0600")
    private val coa1 = Mission("m1", "COA 1", true, listOf(platoon, tanks, phaseLine, objective, attack))
    private val coa2 = Mission("m2", "COA 2", false, listOf(sketch, note))
    private val waypoint = Waypoint("w1", Coordinate(50.09, 8.59), "Rally point", "North of the bridge", WaypointSymbol.CAMP)

    @Test
    fun extraFieldsBoundaryNamesAndAxisWidthSurviveARoundTrip() {
        val detailed = platoon.copy(more = mapOf(TextField.DATE_TIME to "191400ZDEC26", TextField.REINFORCED to "+"))
        val boundary = MissionGraphic("g6", GraphicKind.LINE, listOf(Coordinate(50.1, 8.5), Coordinate(50.2, 8.5)),
            "1-64", "GFGPGLB----F---", otherLabel = "2-7")
        val axis = attack.copy(widthMeters = 800.0)
        val mission = Mission("m3", "COA 3", true, listOf(detailed, boundary, axis))
        val root = JSONObject(MissionCodec.encode(listOf(mission)).toString())
        assertEquals(listOf(mission), MissionCodec.decode(root).missions)
        val properties = root.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
        assertEquals("191400ZDEC26", properties.getJSONObject("fields").getString("dateTime"))
        // A symbol with no extra fields writes none, so older files and newer ones match.
        assertFalse(JSONObject(MissionCodec.encode(listOf(coa1)).toString()).getJSONArray("features")
            .getJSONObject(0).getJSONObject("properties").has("fields"))
    }

    @Test
    fun effectivePeriodsSurviveARoundTripAndAreLimited() {
        val line = MissionGraphic("g7", GraphicKind.LINE, listOf(Coordinate(50.1, 8.5), Coordinate(50.2, 8.6)),
            "X CORPS", "GFFPLCF--------", effectiveFrom = "191400ZDEC26", effectiveTo = "200600ZDEC26")
        val mission = Mission("m4", "COA 4", true, listOf(line))
        val root = JSONObject(MissionCodec.encode(listOf(mission)).toString())
        assertEquals(listOf(mission), MissionCodec.decode(root).missions)
        val properties = root.getJSONArray("features").getJSONObject(0).getJSONObject("properties")
        assertEquals("191400ZDEC26", properties.getString("effectiveFrom"))
        // A graphic with no period writes neither entry.
        val plain = JSONObject(MissionCodec.encode(listOf(Mission("m", "M", true, listOf(line.copy(effectiveFrom = "",
            effectiveTo = ""))))).toString()).getJSONArray("features").getJSONObject(0).getJSONObject("properties")
        assertFalse(plain.has("effectiveFrom") || plain.has("effectiveTo"))
        properties.put("effectiveTo", "X".repeat(40))
        val read = MissionCodec.decode(root).missions.single().items.single() as MissionGraphic
        assertEquals(MissionCodec.DATE_TIME_LIMIT, read.effectiveTo.length)
    }

    @Test
    fun unusableWidthsAndOverlongFieldsAreDropped() {
        val root = JSONObject(MissionCodec.encode(listOf(Mission("m", "M", true,
            listOf(attack.copy(widthMeters = 800.0), platoon)))).toString())
        val features = root.getJSONArray("features")
        features.getJSONObject(0).getJSONObject("properties").put("widthMeters", -5)
        features.getJSONObject(1).getJSONObject("properties")
            .put("fields", JSONObject().put("speed", "123456789012345").put("unknown", "x"))
        val items = MissionCodec.decode(root).missions.single().items
        assertEquals(null, (items[0] as MissionGraphic).widthMeters)
        assertEquals(mapOf(TextField.SPEED to "12345678"), (items[1] as MissionSymbol).more)
    }

    @Test
    fun everythingSurvivesARoundTrip() {
        val json = MissionCodec.encode(listOf(coa1, coa2), listOf(waypoint)).toString()
        val decoded = MissionCodec.decode(JSONObject(json))
        assertEquals(listOf(coa1, coa2), decoded.missions)
        assertEquals(listOf(waypoint), decoded.waypoints)
    }

    @Test
    fun featuresAreOrdinaryGeoJsonTaggedWithMissionAndMgrs() {
        val root = MissionCodec.encode(listOf(coa1), listOf(waypoint))
        assertEquals("FeatureCollection", root.getString("type"))
        assertTrue(MissionCodec.isPackage(root))
        val features = root.getJSONArray("features")
        assertEquals(6, features.length())

        val symbol = features.getJSONObject(0)
        assertEquals("Point", symbol.getJSONObject("geometry").getString("type"))
        assertEquals(8.6, symbol.getJSONObject("geometry").getJSONArray("coordinates").getDouble(0), 0.0)
        val properties = symbol.getJSONObject("properties")
        assertEquals("symbol", properties.getString("kind"))
        assertEquals("SFGPUCI----D---", properties.getString("sidc"))
        assertEquals("m1", properties.getString("mission"))
        assertEquals("COA 1", properties.getString("missionName"))
        assertEquals("1/A", properties.getString("designation"))
        assertTrue(properties.getString("mgrs").startsWith("32U"))

        assertEquals("LineString", features.getJSONObject(2).getJSONObject("geometry").getString("type"))
        val ring = features.getJSONObject(3).getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals("a polygon ring repeats its first position", 4, ring.length())
        assertEquals(ring.getJSONArray(0).toString(), ring.getJSONArray(3).toString())
        assertEquals("arrow", features.getJSONObject(4).getJSONObject("properties").getString("kind"))
        assertEquals("waypoint", features.getJSONObject(5).getJSONObject("properties").getString("kind"))
        assertFalse(features.getJSONObject(5).getJSONObject("properties").has("mission"))
    }

    @Test
    fun emptyMissionsKeepTheirNameAndVisibility() {
        val decoded = MissionCodec.decode(MissionCodec.encode(listOf(Mission("m9", "Branch plan", false))))
        assertEquals(listOf(Mission("m9", "Branch plan", false)), decoded.missions)
    }

    @Test
    fun plainGeoJsonIsNotAPackage() {
        val plain = JSONObject().put("type", "FeatureCollection").put("features", JSONArray())
        assertFalse(MissionCodec.isPackage(plain))
        assertThrows(IllegalArgumentException::class.java) { MissionCodec.decode(plain) }
    }

    @Test
    fun newerPackageVersionsAreRefused() {
        val root = MissionCodec.encode(listOf(coa1))
        root.getJSONObject("gridfield").put("version", MissionCodec.VERSION + 1)
        assertThrows(IllegalArgumentException::class.java) { MissionCodec.decode(root) }
    }

    @Test
    fun malformedFeaturesAreSkippedAndTextIsBounded() {
        val root = MissionCodec.encode(listOf(coa1))
        val features = root.getJSONArray("features")
        // Out of range position, a line with one point, an unknown kind, and a symbol with no code.
        features.getJSONObject(0).getJSONObject("geometry").put("coordinates", JSONArray().put(8.6).put(95.0))
        features.getJSONObject(2).getJSONObject("geometry").put("coordinates", JSONArray().put(JSONArray().put(8.5).put(50.1)))
        features.getJSONObject(3).getJSONObject("properties").put("kind", "hologram")
        features.getJSONObject(1).getJSONObject("properties").put("sidc", "S")
        features.getJSONObject(4).getJSONObject("properties").put("label", "x".repeat(500))
        val items = MissionCodec.decode(root).missions.single().items
        assertEquals(1, items.size)
        assertEquals(40, (items.single() as MissionGraphic).label.length)
    }

    @Test
    fun featuresWithoutADeclaredMissionStillLoad() {
        val root = MissionCodec.encode(listOf(coa1))
        root.getJSONObject("gridfield").remove("missions")
        val mission = MissionCodec.decode(root).missions.single()
        assertEquals("m1", mission.id)
        assertEquals("COA 1", mission.name)
        assertEquals(5, mission.items.size)
    }

    @Test
    fun oversizedPackagesAreRefused() {
        val root = MissionCodec.encode(listOf(coa1))
        val features = root.getJSONArray("features")
        val copy = features.getJSONObject(0).toString()
        repeat(5001) { features.put(JSONObject(copy)) }
        assertThrows(IllegalArgumentException::class.java) { MissionCodec.decode(root) }
    }

    @Test
    fun kmlListsEachMissionAsAFolder() {
        val kml = MissionKml.write(listOf(coa1, coa2.copy(name = "COA <2> & more")), listOf(waypoint))
        assertTrue(kml.startsWith("<?xml"))
        assertEquals(3, Regex("<Folder>").findAll(kml).count())
        assertEquals(8, Regex("<Placemark>").findAll(kml).count())
        assertTrue(kml.contains("<name>COA &lt;2&gt; &amp; more</name>"))
        assertTrue(kml.contains("<Polygon>"))
        assertTrue(kml.contains("8.6,50.1,0"))
        assertTrue(kml.contains("<name>Rally point</name>"))
    }
}
