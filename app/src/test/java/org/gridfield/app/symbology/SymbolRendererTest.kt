package org.gridfield.app.symbology

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolRendererTest {
    private fun render(code: String, labels: SymbolLabels = SymbolLabels()) =
        SymbolRenderer.render(Sidc.parse(code), labels)

    private fun SymbolDrawing.shapes() = elements.filterIsInstance<Element.Shape>()
    private fun SymbolDrawing.labels() = elements.filterIsInstance<Element.Label>()
    private fun SymbolDrawing.outline() = shapes().first { it.stroke != null && it.fill == null }

    @Test
    fun framesFollowIdentityAndBattleDimension() {
        fun shape(code: String) = Frame.of(Sidc.parse(code)).shape
        assertEquals(FrameShape.RECTANGLE, shape("SFGPUCI---"))
        assertEquals(FrameShape.DIAMOND, shape("SHGPUCI---"))
        assertEquals(FrameShape.SQUARE, shape("SNGPUCI---"))
        assertEquals(FrameShape.QUATREFOIL, shape("SUGPUCI---"))
        // Friendly ground equipment and sea surface tracks use the circle.
        assertEquals(FrameShape.CIRCLE, shape("SFGPEVAT--"))
        assertEquals(FrameShape.CIRCLE, shape("SFSPCLDD--"))
        assertEquals(FrameShape.DIAMOND, shape("SHSPCLDD--"))
        assertEquals(FrameShape.OPEN_BOTTOM, shape("SFAPMFF---"))
        assertEquals(FrameShape.OPEN_BOTTOM, shape("SHPP------"))
        assertEquals(FrameShape.OPEN_TOP, shape("SHUPS-----"))
        assertEquals(FrameShape.RECTANGLE, shape("SFFPGS----"))
        assertEquals(FrameShape.DIAMOND, shape("OHVPB-----"))
    }

    @Test
    fun fillColorsAreTheStandardAffiliationColors() {
        fun fill(code: String) = render(code).shapes().first().fill
        assertEquals(0xFF80E0FF.toInt(), fill("SFGPUCI---"))
        assertEquals(0xFFFF8080.toInt(), fill("SHGPUCI---"))
        assertEquals(0xFFAAFFAA.toInt(), fill("SNGPUCI---"))
        assertEquals(0xFFFFFF80.toInt(), fill("SUGPUCI---"))
    }

    @Test
    fun friendlyInfantryCrossesTheFrameCornerToCorner() {
        val drawing = render("SFGPUCI---")
        assertEquals("Combat, Infantry", drawing.name)
        assertTrue(drawing.recognized)
        val cross = listOf(PathOp.Move(25f, 50f), PathOp.Line(175f, 150f), PathOp.Move(25f, 150f), PathOp.Line(175f, 50f))
        assertTrue(drawing.shapes().any { it.ops == cross })
    }

    @Test
    fun hostileInfantryStaysInsideTheDiamond() {
        val cross = listOf(PathOp.Move(60f, 70f), PathOp.Line(140f, 130f), PathOp.Move(60f, 130f), PathOp.Line(140f, 70f))
        val frame = Frame.of(Sidc.parse("SHGPUCI---"))
        assertTrue(render("SHGPUCI---").shapes().any { it.ops == cross })
        // Each end of the cross lies on or inside the diamond's edge.
        cross.filterIsInstance<PathOp.Move>().forEach { assertTrue(it.x >= frame.chord(it.y).first) }
    }

    @Test
    fun mechanizedInfantryCombinesInfantryAndArmor() {
        val infantry = render("SFGPUCI---").elements.size
        val armor = render("SFGPUCA---").elements.size
        val mechanized = render("SFGPUCIZ--")
        assertEquals("Infantry Mechanized", mechanized.name)
        // Each drawing holds the fill and the outline plus its own icon.
        assertEquals((infantry - 2) + (armor - 2) + 2, mechanized.elements.size)
    }

    @Test
    fun textIconsCarryTheStandardLetters() {
        assertEquals(listOf("DD"), render("SHSPCLDD--").labels().map { it.text })
        assertEquals(listOf("F"), render("SNAPMFF---").labels().map { it.text })
        assertEquals(listOf("MI"), render("SFGPUUM---").labels().map { it.text })
        assertEquals(listOf("SF"), render("SFFPGS----").labels().map { it.text })
    }

    @Test
    fun echelonMarksMatchUnitSize() {
        fun dots(code: String) = render(code).shapes().count { it.fill == SymbolDrawing.BLACK && it.stroke == null }
        fun added(code: String) = render(code).elements.size - render("SFGPUCI---").elements.size
        assertEquals(1, dots("SFGPUCI----B---"))
        assertEquals(2, dots("SFGPUCI----C---"))
        assertEquals(3, dots("SFGPUCI----D---"))
        assertEquals(1, added("SFGPUCI----E---"))
        assertEquals(2, added("SFGPUCI----F---"))
        assertEquals(3, added("SFGPUCI----G---"))
        assertEquals(1, added("SFGPUCI----H---"))
        assertEquals(2, added("SFGPUCI----I---"))
        assertEquals(3, added("SFGPUCI----J---"))
        // Marks sit above the frame.
        assertTrue(render("SFGPUCI----D---").bounds.top < 50f)
        assertEquals(50f, render("SFGPUCI---").bounds.top + SymbolDrawing.STROKE / 2, 0.01f)
    }

    @Test
    fun anticipatedAndUncertainSymbolsHaveDashedFrames() {
        assertFalse(render("SFGPUCI---").outline().dashed)
        assertTrue(render("SFGAUCI---").outline().dashed)
        assertTrue(render("SAGPUCI---").outline().dashed)
        assertTrue(render("SSGPUCI---").outline().dashed)
    }

    @Test
    fun damagedAndDestroyedAddSlashes() {
        val plain = render("SFGPUCA---").elements.size
        val damaged = render("SFGDUCA---")
        val destroyed = render("SFGXUCA---")
        assertEquals(plain + 1, damaged.elements.size)
        assertEquals(2, (damaged.elements.last() as Element.Shape).ops.size)
        assertEquals(plain + 1, destroyed.elements.size)
        assertEquals(4, (destroyed.elements.last() as Element.Shape).ops.size)
    }

    @Test
    fun headquartersStaffMovesTheAnchorToItsFreeEnd() {
        val unit = render("SFGPUCI----F---")
        assertEquals(100f, unit.anchorX, 0f)
        assertEquals(100f, unit.anchorY, 0f)
        val headquarters = render("SFGPUCI---AF---")
        assertEquals(25f, headquarters.anchorX, 0f)
        assertEquals(210f, headquarters.anchorY, 0f)
        assertTrue(headquarters.bounds.bottom >= 210f)
    }

    @Test
    fun taskForceAndDummyRaiseTheSymbol() {
        val unit = render("SFGPUCI----F---")
        val taskForce = render("SFGPUCI---EF---")
        val dummy = render("SFGPUCI---FF---")
        assertEquals(unit.elements.size + 1, taskForce.elements.size)
        assertTrue(taskForce.bounds.top < unit.bounds.top)
        assertTrue(dummy.shapes().last { it.stroke != null }.dashed)
        assertTrue(dummy.bounds.top < unit.bounds.top)
    }

    @Test
    fun installationsCarryTheBarAboveTheFrame() {
        val drawing = render("SFGPIB----H----")
        assertEquals("Military Base/Facility", drawing.name)
        assertTrue(drawing.bounds.top <= 38f)
    }

    @Test
    fun spaceTracksAddTheFilledCap() {
        assertEquals(render("SFAP------").elements.size + 1, render("SFPP------").elements.size)
    }

    @Test
    fun textModifiersLandAroundTheFrame() {
        val drawing = render("SFGPEVAT--", SymbolLabels(designation = "A12", higherFormation = "2BCT",
            quantity = "4", additionalInfo = "M1A2"))
        val labels = drawing.labels().associateBy { it.text }
        assertEquals(TextAnchor.END, labels.getValue("A12").anchor)
        assertTrue(labels.getValue("A12").x < 40f)
        assertEquals(TextAnchor.START, labels.getValue("2BCT").anchor)
        assertTrue(labels.getValue("2BCT").x > 160f)
        assertTrue(labels.getValue("4").y < 40f)
        assertTrue(labels.getValue("M1A2").x > 160f)
        assertTrue(drawing.bounds.left < 0f)
    }

    @Test
    fun jokerAndFakerUseTheFriendlyFrameFilledRed() {
        listOf("SJGPUCI---", "SKGPUCI---").forEach { code ->
            assertEquals(FrameShape.RECTANGLE, Frame.of(Sidc.parse(code)).shape)
            assertEquals(0xFFFF8080.toInt(), render(code).shapes().first().fill)
        }
        assertEquals(FrameShape.OPEN_BOTTOM, Frame.of(Sidc.parse("SJAPMFF---")).shape)
        assertEquals(FrameShape.CIRCLE, Frame.of(Sidc.parse("SKSPCLDD--")).shape)
    }

    @Test
    fun mobilityMarksSitUnderTheFrame() {
        val plain = render("SFGPEVAT--")
        Mobility.entries.forEach { mobility ->
            val drawn = render(Sidc.parse("SFGPEVAT--").withMobility(mobility).code)
            assertTrue(mobility.title, drawn.elements.size > plain.elements.size)
            assertTrue(mobility.title, drawn.bounds.bottom > plain.bounds.bottom)
            assertEquals(plain.bounds.top, drawn.bounds.top, 0f)
            assertTrue(mobility.title, drawn.bounds.left >= plain.bounds.left - 4f)
            assertEquals(plain.anchorY, drawn.anchorY, 0f)
        }
        // Wheeled: an axle and two wheels. Cross country adds a third wheel.
        assertEquals(plain.elements.size + 3, render("SFGPEVAT--MO").elements.size)
        assertEquals(plain.elements.size + 4, render("SFGPEVAT--MP").elements.size)
        assertEquals(plain.elements.size + 1, render("SFGPEVAT--MQ").elements.size)
    }

    @Test
    fun fullyCapableAndFullToCapacityAddAConditionBar() {
        val plain = render("SFGPUCA---")
        val capable = render("SFGCUCA---")
        val full = render("SFGFUCA---")
        assertEquals(plain.elements.size + 1, capable.elements.size)
        assertEquals(0xFF00FF00.toInt(), (capable.elements.last() as Element.Shape).fill)
        assertEquals(0xFF00B4F0.toInt(), (full.elements.last() as Element.Shape).fill)
        assertTrue(capable.bounds.bottom > plain.bounds.bottom)
        // The bar clears a mobility mark instead of overlapping it.
        val bar = SymbolDrawing.boundsOf(render("SFGCEVAT--MQ").elements.last())!!
        val track = SymbolDrawing.boundsOf(render("SFGPEVAT--MQ").elements.last())!!
        assertTrue(bar.top > track.bottom)
    }

    @Test
    fun towedArraysAndBargeFollowTheStandardShapes() {
        val plain = render("SFSPCLDD--").elements.size
        // A line, a block at each end, and a diamond between them.
        assertEquals(plain + 4, render("SFSPCLDD--NS").elements.size)
        // The long array has three blocks and two diamonds.
        assertEquals(plain + 6, render("SFSPCLDD--NL").elements.size)
        val barge = render("SFGPEVAT--MX").shapes().last()
        assertTrue(barge.ops.last() is PathOp.Close)
        // Runners that turn up at the ends sit lower so they clear the frame.
        val sled = SymbolDrawing.boundsOf(render("SFGPEVAT--MV").elements.last())!!
        assertTrue(sled.top >= 160f)
    }

    @Test
    fun otherTextFieldsStackInRowsBesideTheFrame() {
        val drawing = render("SFGPUCI----E--", SymbolLabels(designation = "A", higherFormation = "1-64",
            additionalInfo = "INFO", more = mapOf(
                TextField.DATE_TIME to "191400Z", TextField.ALTITUDE to "300", TextField.LOCATION to "NV1234",
                TextField.TYPE to "M2", TextField.SPEED to "40", TextField.REINFORCED to "+",
                TextField.STAFF_COMMENTS to "CMT", TextField.EVALUATION to "B2", TextField.EFFECTIVENESS to "80",
                TextField.IFF to "M3")))
        val labels = drawing.labels().associateBy { it.text }
        val left = listOf("191400Z", "300/NV1234", "M2", "A", "40").map(labels::getValue)
        val right = listOf("(+)", "CMT", "INFO", "1-64", "B2/80/M3").map(labels::getValue)
        assertTrue(left.all { it.anchor == TextAnchor.END && it.x < drawing.frame.left })
        assertTrue(right.all { it.anchor == TextAnchor.START && it.x > drawing.frame.right })
        assertEquals(left.map { it.y }, left.map { it.y }.sorted())
        assertEquals(left.map { it.y }, right.map { it.y })
        assertEquals(5, left.map { it.y }.toSet().size)
    }

    @Test
    fun countryCodeAndSpecialHeadquartersAreShown() {
        assertTrue(render("SFGPUCI-----US-").labels().any { it.text == "US" })
        assertTrue(render("SFGPUCI--------").labels().isEmpty())
        val reduced = render("SHGPUCI-----RS-", SymbolLabels(more = mapOf(TextField.REINFORCED to "-")))
        assertTrue(reduced.labels().any { it.text == "(-) RS" })
        // A special headquarters is named inside the frame, in place of the icon.
        val plain = render("SFGPUCI---")
        val named = render("SFGPUCI---", SymbolLabels(more = mapOf(TextField.SPECIAL_HEADQUARTERS to "TAC")))
        val label = named.labels().single { it.text == "TAC" }
        assertEquals(100f, label.x, 0f)
        assertTrue(named.shapes().size < plain.shapes().size)
    }

    @Test
    fun violentAndOperationalActivitiesMarkTheFrameCorners() {
        fun corners(code: String) = render(code).shapes().count { it.fill == SymbolDrawing.BLACK && it.ops.size == 20 }
        assertEquals(1, corners("OFVPA-----"))
        assertEquals(1, corners("OHOPK-----"))
        assertEquals(1, corners("ONVPB-----"))
        assertEquals(1, corners("OUOPP-----"))
        // Locations and items keep the plain ground frame.
        assertEquals(0, corners("OFLPB-----"))
        assertEquals(0, corners("SFGPUCI---"))
        assertEquals(FrameShape.DIAMOND, Frame.of(Sidc.parse("OHVPA-----")).shape)
    }

    @Test
    fun catalogEntriesCarryTheStandardsMeaning() {
        fun name(code: String) = SymbolCatalog.find(Sidc.parse(code))?.takeIf { it.exact }?.def?.name
        assertEquals("Medical Facility, Hospital", name("SFGPIXH---"))
        assertEquals("Military Materiel Facility, Nuclear Energy", name("SFGPIMF---"))
        assertEquals("Weapon, Grenade Launcher", name("SFGPEWZ---"))
        assertEquals("Armor, Wheeled", name("SHGPUCAW--"))
        assertEquals(listOf("CC"), render("SFSPCLCC--").labels().map { it.text })
        // The tank is one stroked path on top of the bare equipment frame.
        assertEquals(1, render("SFGPEVAT--").shapes().size - render("SFGPE-----").shapes().size)
    }

    @Test
    fun theCatalogCoversTheStandardsTables() {
        assertTrue(SymbolCatalog.symbols.size > 1200)
        SymbolGroup.entries.forEach { assertTrue(it.title, SymbolCatalog.inGroup(it).isNotEmpty()) }
        // Names are unique within a group, so the picker never shows two alike.
        SymbolGroup.entries.forEach { group ->
            val names = SymbolCatalog.inGroup(group).map { it.name }
            assertEquals(group.title, names.size, names.toSet().size)
        }
        // A few that the hand drawn set never had.
        listOf("SFGPUCEC--", "SFGPUCIS--", "SFAPCH----", "SFAPWM----", "OFOPHT----", "EFIPA-----", "IFGPSRD---").forEach {
            assertTrue(it, render(it).recognized)
        }
        // Sea surface combatants carry an icon where the frame used to be empty.
        assertTrue(render("SFSPC-----").elements.size > render("SFSP------").elements.size)
    }

    @Test
    fun emergencyAndSignalsSymbolsTakeTheFrameTheTablesGive() {
        // Natural events are drawn with no frame.
        val event = SymbolCatalog.symbols.first { it.family == FrameFamily.NONE && it.group == SymbolGroup.EMERGENCY }
        val bare = SymbolRenderer.render(event.sidc(Affiliation.FRIEND))
        assertTrue(bare.recognized)
        assertTrue(bare.shapes().none { it.ops == Frame.of(event.sidc(Affiliation.FRIEND)).outline })
        // Emergency equipment takes the round frame and incidents the unit frame.
        val equipment = SymbolCatalog.symbols.first { it.family == FrameFamily.EQUIPMENT && it.group == SymbolGroup.EMERGENCY }
        assertEquals(FrameShape.CIRCLE, Frame.of(equipment.sidc(Affiliation.FRIEND), equipment.family).shape)
        assertEquals(FrameShape.RECTANGLE, Frame.of(Sidc.parse("EFIPA-----"), FrameFamily.UNIT).shape)
        // Signals intelligence follows the battle dimension, as warfighting does.
        assertEquals(FrameShape.OPEN_BOTTOM, Frame.of(Sidc.parse("IFAPSRD---")).shape)
        assertEquals(FrameShape.OPEN_TOP, Frame.of(Sidc.parse("IHUPSRM---")).shape)
        assertTrue(render("IFPPSRD---").shapes().any { it.ops == Frame.spaceCap(Identity.FRIEND) })
    }

    @Test
    fun seaMinesLeaveTheFrameUnfilled() {
        val mine = render("SHUPWM----")
        val frame = Frame.of(Sidc.parse("SHUPWM----"))
        assertTrue(mine.recognized)
        assertTrue(mine.shapes().none { it.ops == frame.area })
        assertEquals(0xFFFF0000.toInt(), mine.shapes().first { it.ops == frame.outline }.stroke)
        // Other subsurface tracks are filled and outlined in black as usual.
        val submarine = render("SHUPS-----")
        assertTrue(submarine.shapes().any { it.ops == frame.area && it.fill == frame.fill })
    }

    @Test
    fun iconsThatTakeTheFrameColorFollowTheIdentity() {
        val friend = render("SFGPUCIZ--").shapes()
        val hostile = render("SHGPUCIZ--").shapes()
        // The frame fill is the only color that differs between the two.
        assertEquals(setOf(0xFF80E0FF.toInt()), friend.mapNotNull { it.fill }.toSet() - SymbolDrawing.BLACK)
        assertEquals(setOf(0xFFFF8080.toInt()), hostile.mapNotNull { it.fill }.toSet() - SymbolDrawing.BLACK)
    }

    @Test
    fun boundarySizeMarksFollowTheEchelon() {
        assertEquals("II", GraphicLayout.echelonMark(Echelon.BATTALION))
        assertEquals("III", GraphicLayout.echelonMark(Echelon.REGIMENT))
        assertEquals("X", GraphicLayout.echelonMark(Echelon.BRIGADE))
        assertEquals("XX", GraphicLayout.echelonMark(Echelon.DIVISION))
        assertEquals("XXXXXX", GraphicLayout.echelonMark(Echelon.REGION))
        assertEquals(3, GraphicLayout.echelonMark(Echelon.PLATOON).length)
        assertEquals("I", GraphicLayout.echelonMark(Echelon.COMPANY))
        assertEquals(Echelon.entries.size, Echelon.entries.map(GraphicLayout::echelonMark).toSet().size)
        assertEquals(listOf(0.5f), GraphicLayout.boundaryStations(300f))
        assertEquals(3, GraphicLayout.boundaryStations(900f).size)
        // A name beside a line running up the screen is pushed out by half its width, so it clears the line.
        assertEquals(GraphicLayout.SIDE_GAP + 40f, GraphicLayout.sideReach(1f, 0f, 80f, 14f), 0.001f)
        assertEquals(GraphicLayout.SIDE_GAP + 7f, GraphicLayout.sideReach(0f, -1f, 80f, 14f), 0.001f)
        assertEquals(MeasureStyle.BOUNDARY, ControlMeasures.find(Sidc.parse("GFGPGLB----F---"))?.style)
    }

    @Test
    fun axisOfAdvanceWidthFollowsTheGroundWidth() {
        assertEquals(17f, GraphicLayout.axisWidth(null, 2.0), 0f)
        assertEquals(50f, GraphicLayout.axisWidth(100.0, 2.0), 0f)
        // Far out it never gets thinner than the default, and close in it stops growing.
        assertEquals(17f, GraphicLayout.axisWidth(100.0, 50.0), 0f)
        assertEquals(400f, GraphicLayout.axisWidth(5000.0, 1.0), 0f)
    }

    @Test
    fun exerciseIdentitiesAreMarked() {
        assertEquals(listOf("X"), render("SDGPU-----").labels().map { it.text })
        assertEquals(listOf("J"), render("SJGPU-----").labels().map { it.text })
        assertEquals(listOf("K"), render("SKGPU-----").labels().map { it.text })
    }

    @Test
    fun unlistedFunctionsFallBackToTheirParent() {
        val child = SymbolCatalog.find(Sidc.parse("SFGPUCIZX-"))
        assertNotNull(child)
        assertEquals("Infantry Mechanized", child!!.def.name)
        assertFalse(child.exact)
        val drawing = render("SFGPUCIZX-")
        assertFalse(drawing.recognized)
        assertEquals("Infantry Mechanized", drawing.name)
        // An unlisted branch still draws its frame.
        val unknown = render("SFGPZZZZZZ")
        assertFalse(unknown.recognized)
        assertEquals(2, unknown.elements.size)
        assertNull(SymbolCatalog.find(Sidc.parse("WFGPUCI---")))
    }

    @Test
    fun everyCatalogEntryRendersForEveryIdentity() {
        val affiliations = listOf(Affiliation.FRIEND, Affiliation.HOSTILE, Affiliation.NEUTRAL, Affiliation.UNKNOWN)
        SymbolCatalog.symbols.forEach { def ->
            affiliations.forEach { affiliation ->
                val sidc = def.sidc(affiliation)
                assertEquals(15, sidc.code.length)
                val drawing = SymbolRenderer.render(sidc)
                assertEquals(def.name, drawing.name)
                assertTrue("${sidc.code} recognized", drawing.recognized)
                assertTrue(drawing.bounds.width > 0 && drawing.bounds.height > 0)
            }
        }
        assertEquals(SymbolCatalog.symbols.size, SymbolCatalog.symbols.map { it.key }.toSet().size)
    }

    @Test
    fun svgOutputIsSelfContained() {
        val svg = render("SHGPUCIZ---F---", SymbolLabels(designation = "1<2")).toSvg()
        assertTrue(svg.startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\""))
        assertTrue(svg.endsWith("</svg>"))
        assertTrue(svg.contains("fill=\"#FF8080\""))
        assertTrue(svg.contains("M 100,28 L 172,100 L 100,172 L 28,100 Z"))
        assertTrue(svg.contains("1&lt;2"))
        assertTrue(render("SFGAUCI---").toSvg().contains("stroke-dasharray"))
    }

    @Test
    fun controlPointsRenderWithTheirAbbreviation() {
        val checkpoint = render("GFGPGPPK--", SymbolLabels(designation = "7"))
        assertEquals("Checkpoint", checkpoint.name)
        assertEquals(listOf("CKP", "7"), checkpoint.labels().map { it.text })
        assertEquals(160f, checkpoint.anchorY, 0f)
        assertEquals("Point target", render("GHFPPTS---").name)
        assertEquals(100f, render("GHFPPTS---").anchorY, 0f)
        assertThrows(IllegalArgumentException::class.java) { render("GFGPGLP---") }
    }

    @Test
    fun contactCoordinationAndDecisionPointsHaveTheirOwnShapes() {
        val contact = render("GFGPGPPC--", SymbolLabels(designation = "12"))
        assertEquals(listOf("12"), contact.labels().map { it.text })
        assertEquals(100f, contact.labels().single().x, 0f)
        assertEquals(160f, contact.anchorY, 0f)
        assertTrue(render("GFGPGPPC--").labels().isEmpty())

        // A contact point is a box on a stem, and the stem ends on the location.
        assertEquals(5, contact.outline().ops.size)
        assertEquals(160f, contact.bounds.bottom, 3f)

        val coordination = render("GFGPGPPO--", SymbolLabels(designation = "3"))
        assertEquals(100f, coordination.anchorY, 0f)
        // The standard gives a coordination point no text.
        assertTrue(coordination.labels().isEmpty())
        assertEquals(4, coordination.shapes().last().ops.size)

        val decision = render("GFGPGPPD--", SymbolLabels(designation = "4"))
        assertEquals(100f, decision.anchorY, 0f)
        assertEquals(100f, decision.labels().single().x, 0f)
        assertEquals(11, decision.outline().ops.size)
        // A long name is cut to what fits inside the marker.
        assertEquals("ALPH", render("GFGPGPPD--", SymbolLabels(designation = "ALPHA")).labels().single().text)
    }


    @Test
    fun controlMeasuresResolveFromTheirCodes() {
        val phaseLine = ControlMeasures.find(Sidc.parse("GFGPGLP--------"))
        assertEquals("Phase line", phaseLine?.name)
        assertEquals(MeasureGeometry.LINE, phaseLine?.geometry)
        assertEquals("PL RED", phaseLine?.caption(" red ".uppercase()))
        assertEquals("OBJ", ControlMeasures.find(Sidc.parse("GFGPOAO---"))?.caption(""))
        // Only fire support lines and areas show an effective period, and one end of it is enough.
        val noFire = ControlMeasures.find(Sidc.parse("GFFPACNI--"))
        assertEquals("NFA\n191400ZDEC26", noFire?.caption("", "191400ZDEC26", ""))
        assertEquals("PL RED", phaseLine?.caption("RED", "191400ZDEC26", "200600ZDEC26"))
        assertFalse(ControlMeasures.find(Sidc.parse("GFFPPTS---"))!!.timed)
        // Both axes of advance are wide arrows, and only the main attack closes its shaft.
        assertEquals(MeasureStyle.WIDE_MAIN_ARROW, ControlMeasures.find(Sidc.parse("GFGPOLAGM-"))?.style)
        assertEquals(MeasureStyle.WIDE_ARROW, ControlMeasures.find(Sidc.parse("GFGPOLAGS-"))?.style)
        assertTrue(MeasureStyle.WIDE_MAIN_ARROW.wide && MeasureStyle.WIDE_ARROW.wide && !MeasureStyle.MAIN_ARROW.wide)
        assertEquals(MeasureGeometry.ARROW, ControlMeasures.find(Sidc.parse("GHGPOLAGM-"))?.geometry)
        assertNull(ControlMeasures.find(Sidc.parse("SFGPUCI---")))
        assertEquals(ControlMeasures.all.size, ControlMeasures.all.map { it.key }.toSet().size)
        ControlMeasures.all.forEach { assertEquals(it, ControlMeasures.find(it.sidc(Affiliation.FRIEND))) }
    }
}
