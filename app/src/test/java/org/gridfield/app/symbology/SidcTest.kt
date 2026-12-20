package org.gridfield.app.symbology

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SidcTest {
    @Test
    fun readsEachPositionOfAFriendlyInfantryPlatoon() {
        val sidc = Sidc.parse("SFGPUCI----D---")
        assertEquals('S', sidc.scheme)
        assertEquals(Affiliation.FRIEND, sidc.affiliation)
        assertEquals(Dimension.GROUND, sidc.dimension)
        assertEquals(Status.PRESENT, sidc.status)
        assertEquals("UCI---", sidc.function)
        assertEquals(Echelon.PLATOON, sidc.echelon)
        assertFalse(sidc.headquarters)
        assertFalse(sidc.taskForce)
        assertFalse(sidc.feintDummy)
    }

    @Test
    fun padsShortCodesAndAcceptsTheWildcard() {
        assertEquals("SHGPUCA--------", Sidc.parse("shgpuca---").code)
        assertEquals("S-G-UCI--------", Sidc.parse("S*G*UCI---*****").code)
        assertEquals(Affiliation.UNKNOWN, Sidc.parse("S*G*UCI---").affiliation)
    }

    @Test
    fun rejectsCodesThatAreNotSymbolCodes() {
        assertThrows(IllegalArgumentException::class.java) { Sidc.parse("SFGP") }
        assertThrows(IllegalArgumentException::class.java) { Sidc.parse("SFGPUCI----D----X") }
        assertThrows(IllegalArgumentException::class.java) { Sidc.parse("SFGP UCI---") }
        assertThrows(IllegalArgumentException::class.java) { Sidc.parse("1FGPUCI---") }
        assertNull(Sidc.parseOrNull("not a code"))
    }

    @Test
    fun mapsEveryAffiliationToItsIdentityGroup() {
        val expected = mapOf(
            'P' to Identity.UNKNOWN, 'U' to Identity.UNKNOWN, 'G' to Identity.UNKNOWN, 'W' to Identity.UNKNOWN,
            'F' to Identity.FRIEND, 'A' to Identity.FRIEND, 'D' to Identity.FRIEND, 'M' to Identity.FRIEND,
            'N' to Identity.NEUTRAL, 'L' to Identity.NEUTRAL,
            'H' to Identity.HOSTILE, 'S' to Identity.HOSTILE, 'J' to Identity.HOSTILE, 'K' to Identity.HOSTILE
        )
        expected.forEach { (code, identity) ->
            assertEquals("affiliation $code", identity, Sidc.parse("S${code}GPUCI---").affiliation.identity)
        }
        assertTrue(Sidc.parse("SAGPUCI---").affiliation.uncertain)
        assertTrue(Sidc.parse("SSGPUCI---").affiliation.uncertain)
        assertFalse(Sidc.parse("SHGPUCI---").affiliation.uncertain)
    }

    @Test
    fun readsTheHeadquartersTaskForceAndDummyModifier() {
        fun flags(modifier: Char) = Sidc.parse("SFGPUCI---${modifier}F---").let {
            Triple(it.headquarters, it.taskForce, it.feintDummy)
        }
        assertEquals(Triple(false, false, false), flags('-'))
        assertEquals(Triple(true, false, false), flags('A'))
        assertEquals(Triple(true, true, false), flags('B'))
        assertEquals(Triple(true, false, true), flags('C'))
        assertEquals(Triple(true, true, true), flags('D'))
        assertEquals(Triple(false, true, false), flags('E'))
        assertEquals(Triple(false, false, true), flags('F'))
        assertEquals(Triple(false, true, true), flags('G'))
    }

    @Test
    fun installationsHaveNoEchelon() {
        val sidc = Sidc.parse("SFGPIB----H----")
        assertTrue(sidc.installation)
        assertNull(sidc.echelon)
        assertTrue(Sidc.parse("SHGPIMF--------").installation)
        assertFalse(Sidc.parse("SFGPUCI----D---").installation)
    }

    @Test
    fun rewritesAffiliationStatusAndSize() {
        val changed = Sidc.parse("SFGPUCI----D---").with(
            affiliation = Affiliation.HOSTILE, status = Status.DAMAGED, echelon = Echelon.BATTALION,
            headquarters = true
        )
        assertEquals("SHGDUCI---AF---", changed.code)
        assertEquals("SFGPUCI--------", Sidc.parse("SFGPUCI----D---").with(echelon = null).code)
    }

    @Test
    fun readsAndWritesMobility() {
        val tank = Sidc.parse("SFGPEVAT--")
        assertNull(tank.mobility)
        assertTrue(tank.isGroundEquipment)
        assertFalse(Sidc.parse("SFGPUCI---").isGroundEquipment)
        val tracked = tank.withMobility(Mobility.TRACKED)
        assertEquals("SFGPEVAT--MQ---", tracked.code)
        assertEquals(Mobility.TRACKED, tracked.mobility)
        assertNull(tracked.echelon)
        // Affiliation and status changes leave the mobility in place.
        assertEquals("SHGDEVAT--MQ---", tracked.with(affiliation = Affiliation.HOSTILE, status = Status.DAMAGED).code)
        assertEquals("SFGPEVAT-------", tracked.withMobility(null).code)
        assertEquals(Mobility.TOWED_ARRAY_LONG, Sidc.parse("SFSPCLDD--NL").mobility)
        // Clearing mobility on a unit keeps its size.
        assertEquals("SFGPUCI----D---", Sidc.parse("SFGPUCI----D---").withMobility(null).code)
        assertEquals(Mobility.entries.size, Mobility.entries.map { it.code }.toSet().size)
    }

    @Test
    fun readsAndWritesCountryAndOrderOfBattle() {
        val plain = Sidc.parse("SFGPUCI----D---")
        assertEquals("", plain.country)
        assertNull(plain.orderOfBattle)
        val tagged = plain.withCountry("us").withOrderOfBattle(OrderOfBattle.GROUND)
        assertEquals("SFGPUCI----DUSG", tagged.code)
        assertEquals("US", tagged.country)
        assertEquals(OrderOfBattle.GROUND, tagged.orderOfBattle)
        assertEquals("SFGPUCI----D---", tagged.withCountry("").withOrderOfBattle(null).code)
        // Anything but two letters is not a country code.
        assertEquals("SFGPUCI----D---", plain.withCountry("U1").code)
        assertEquals("SFGPUCI----D---", plain.withCountry("USA").code)
    }

    @Test
    fun buildsCodesFromTheirParts() {

        assertEquals("SNAPMFF--------", Sidc.of('S', Affiliation.NEUTRAL, 'A', Status.PRESENT, "MFF").code)
        assertEquals("GFGAGLP--------", Sidc.of('G', Affiliation.FRIEND, 'G', Status.ANTICIPATED, "GLP").code)
    }
}
