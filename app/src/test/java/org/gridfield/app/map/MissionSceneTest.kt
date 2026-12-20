package org.gridfield.app.map

import org.gridfield.app.data.Coordinate
import org.gridfield.app.data.GraphicKind
import org.gridfield.app.data.Mission
import org.gridfield.app.data.MissionGraphic
import org.gridfield.app.data.MissionSymbol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionSceneTest {
    private val platoon = MissionSymbol("s1", Coordinate(50.1, 8.6), "SFGPUCI----D---", "1/A")
    private val twin = MissionSymbol("s2", Coordinate(50.2, 8.7), "SFGPUCI----D---", "1/A")
    private val enemy = MissionSymbol("s3", Coordinate(50.3, 8.8), "SHGPUCA----E---")
    private val phaseLine = MissionGraphic("g1", GraphicKind.LINE, listOf(Coordinate(50.11, 8.5), Coordinate(50.11, 8.8)),
        "RED", "GFGPGLP--------")
    private val attack = MissionGraphic("g2", GraphicKind.ARROW, listOf(Coordinate(50.1, 8.6), Coordinate(50.13, 8.69)),
        sidc = "GHGAOLAGM------")
    private val sketch = MissionGraphic("g3", GraphicKind.FREEHAND, listOf(Coordinate(50.1, 8.6), Coordinate(50.2, 8.7)))
    private val note = MissionGraphic("g4", GraphicKind.TEXT, listOf(Coordinate(50.12, 8.65)))

    private fun graphics(scene: JSONObject) =
        scene.getJSONArray("graphics").let { list -> List(list.length()) { list.getJSONObject(it) } }

    @Test
    fun mainAttackAxesAndEffectivePeriodsReachTheScene() {
        fun axis(code: String) = MissionGraphic("a", GraphicKind.ARROW, listOf(Coordinate(50.1, 8.5), Coordinate(50.2, 8.6)),
            "", code)
        val fscl = MissionGraphic("f", GraphicKind.LINE, listOf(Coordinate(50.1, 8.5), Coordinate(50.2, 8.6)),
            "X CORPS", "GFFPLCF--------", effectiveFrom = "191400ZDEC26", effectiveTo = "200600ZDEC26")
        // A phase line is not a timed graphic, so a period stored on one is not shown.
        val timedPhaseLine = fscl.copy(id = "p", sidc = "GFGPGLP--------")
        val drawn = graphics(MissionScene.build(listOf(Mission("m1", "COA 1", true,
            listOf(axis("GFGPOLAGM------"), axis("GFGPOLAGS------"), fscl, timedPhaseLine)))))
        assertEquals("wide", drawn[0].getString("style"))
        assertTrue(drawn[0].getBoolean("mainAttack"))
        assertEquals("wide", drawn[1].getString("style"))
        assertFalse(drawn[1].getBoolean("mainAttack"))
        assertEquals("FSCL X CORPS\n191400ZDEC26 - 200600ZDEC26", drawn[2].getString("caption"))
        assertEquals("PL X CORPS", drawn[3].getString("caption"))
    }

    @Test
    fun boundariesAndWideAxesCarryTheirLayout() {
        val boundary = MissionGraphic("g5", GraphicKind.LINE, listOf(Coordinate(50.1, 8.5), Coordinate(50.2, 8.5)),
            "1-64", "GFGPGLB----F---", otherLabel = "2-7")
        val axis = attack.copy(widthMeters = 600.0)
        val drawn = graphics(MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(boundary, axis, phaseLine)))))
        assertEquals("boundary", drawn[0].getString("style"))
        assertEquals("II", drawn[0].getString("echelon"))
        assertEquals("1-64", drawn[0].getString("caption"))
        assertEquals("2-7", drawn[0].getString("other"))
        assertEquals(600.0, drawn[1].getDouble("widthMeters"), 0.0)
        // Other lines carry no size mark, and an axis with no width leaves the field out.
        assertEquals("", drawn[2].getString("echelon"))
        assertFalse(graphics(MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(attack)))))[0].has("widthMeters"))
    }

    @Test
    fun symbolsThatDifferOnlyInAnExtraFieldGetTheirOwnPicture() {
        val dated = platoon.copy(id = "s9", more = mapOf(org.gridfield.app.symbology.TextField.DATE_TIME to "191400Z"))
        val scene = MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(platoon, dated))))
        assertEquals(2, scene.getJSONObject("images").length())
    }

    @Test
    fun hiddenMissionsAreLeftOut() {
        val scene = MissionScene.build(listOf(
            Mission("m1", "COA 1", true, listOf(platoon, phaseLine)),
            Mission("m2", "COA 2", false, listOf(enemy, attack))
        ))
        assertEquals(1, scene.getJSONArray("symbols").length())
        assertEquals(1, scene.getJSONArray("graphics").length())
        assertEquals("s1", scene.getJSONArray("symbols").getJSONObject(0).getString("id"))
    }

    @Test
    fun identicalSymbolsShareOnePicture() {
        val scene = MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(platoon, twin, enemy))))
        val symbols = scene.getJSONArray("symbols")
        val images = scene.getJSONObject("images")
        assertEquals(3, symbols.length())
        assertEquals(2, images.length())
        assertEquals(symbols.getJSONObject(0).getString("image"), symbols.getJSONObject(1).getString("image"))
        val image = images.getJSONObject(symbols.getJSONObject(0).getString("image"))
        assertTrue(image.getString("svg").startsWith("<svg"))
        // The map anchor lies inside the picture.
        assertTrue(image.getDouble("anchorX") in 0.0..image.getDouble("width"))
        assertTrue(image.getDouble("anchorY") in 0.0..image.getDouble("height"))
        val at = symbols.getJSONObject(2).getJSONArray("at")
        assertEquals(8.8, at.getDouble(0), 1e-9)
        assertEquals(50.3, at.getDouble(1), 1e-9)
    }

    @Test
    fun graphicsCarryTheirControlMeasureStyle() {
        val scene = MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(phaseLine, attack, sketch, note))))
        val (line, arrow, freehand, text) = graphics(scene)
        assertEquals("line", line.getString("kind"))
        assertEquals("#0b4fa8", line.getString("color"))
        assertEquals("PL RED", line.getString("caption"))
        assertFalse(line.getBoolean("dashed"))
        assertEquals(8.5, line.getJSONArray("points").getJSONArray(0).getDouble(0), 1e-9)

        assertEquals("arrow", arrow.getString("kind"))
        assertEquals("#c81e1e", arrow.getString("color"))
        assertTrue(arrow.getBoolean("dashed"))

        assertEquals("line", freehand.getString("kind"))
        assertEquals("plain", freehand.getString("style"))
        assertEquals("#16181b", freehand.getString("color"))
        assertEquals("", freehand.getString("caption"))

        assertEquals("text", text.getString("kind"))
        assertEquals("Label", text.getString("caption"))
    }

    @Test
    fun shapesWithTooFewPointsAreSkipped() {
        val broken = MissionGraphic("g9", GraphicKind.AREA, listOf(Coordinate(50.0, 8.0), Coordinate(50.1, 8.1)))
        val scene = MissionScene.build(listOf(Mission("m1", "COA 1", true, listOf(broken, sketch))))
        assertEquals(1, scene.getJSONArray("graphics").length())
    }
}
