package org.gridfield.app.symbology

import java.util.Locale

/** Standard identity groups, which decide the frame shape and fill color. */
enum class Identity { UNKNOWN, FRIEND, NEUTRAL, HOSTILE }

enum class Dimension(val code: Char, val title: String) {
    SPACE('P', "Space"),
    AIR('A', "Air"),
    GROUND('G', "Ground"),
    SEA_SURFACE('S', "Sea surface"),
    SUBSURFACE('U', "Subsurface"),
    SOF('F', "Special operations"),
    OTHER('X', "Other"),
    UNKNOWN('Z', "Unknown")
}

enum class Status(val code: Char, val title: String) {
    PRESENT('P', "Present"),
    ANTICIPATED('A', "Anticipated or planned"),
    FULLY_CAPABLE('C', "Present, fully capable"),
    DAMAGED('D', "Present, damaged"),
    DESTROYED('X', "Present, destroyed"),
    FULL_TO_CAPACITY('F', "Present, full to capacity")
}

/** How equipment moves, from positions 11 and 12 of the symbol code. */
enum class Mobility(val code: String, val title: String) {
    WHEELED("MO", "Wheeled, limited cross country"),
    CROSS_COUNTRY("MP", "Wheeled, cross country"),
    TRACKED("MQ", "Tracked"),
    WHEELED_AND_TRACKED("MR", "Wheeled and tracked"),
    TOWED("MS", "Towed"),
    RAIL("MT", "Rail"),
    OVER_SNOW("MU", "Over snow"),
    SLED("MV", "Sled"),
    PACK_ANIMALS("MW", "Pack animals"),
    BARGE("MX", "Barge"),
    AMPHIBIOUS("MY", "Amphibious"),
    TOWED_ARRAY_SHORT("NS", "Towed array, short"),
    TOWED_ARRAY_LONG("NL", "Towed array, long")
}

/** Which order of battle a symbol belongs to, from position 15 of the symbol code. */
enum class OrderOfBattle(val code: Char, val title: String) {
    AIR('A', "Air"),
    ELECTRONIC('E', "Electronic"),
    CIVILIAN('C', "Civilian"),
    GROUND('G', "Ground"),
    MARITIME('N', "Maritime"),
    STRATEGIC('S', "Strategic force related")
}

/** Unit size, from position 12 of the symbol code. */
enum class Echelon(val code: Char, val title: String) {
    TEAM('A', "Team or crew"),
    SQUAD('B', "Squad"),
    SECTION('C', "Section"),
    PLATOON('D', "Platoon"),
    COMPANY('E', "Company"),
    BATTALION('F', "Battalion"),
    REGIMENT('G', "Regiment or group"),
    BRIGADE('H', "Brigade"),
    DIVISION('I', "Division"),
    CORPS('J', "Corps"),
    ARMY('K', "Army"),
    ARMY_GROUP('L', "Army group"),
    REGION('M', "Region"),
    COMMAND('N', "Command")
}

enum class Affiliation(
    val code: Char,
    val title: String,
    val identity: Identity,
    /** Pending, assumed, and suspect identities are drawn with a dashed frame. */
    val uncertain: Boolean = false,
    val exercise: Boolean = false
) {
    PENDING('P', "Pending", Identity.UNKNOWN, uncertain = true),
    UNKNOWN('U', "Unknown", Identity.UNKNOWN),
    ASSUMED_FRIEND('A', "Assumed friend", Identity.FRIEND, uncertain = true),
    FRIEND('F', "Friend", Identity.FRIEND),
    NEUTRAL('N', "Neutral", Identity.NEUTRAL),
    SUSPECT('S', "Suspect", Identity.HOSTILE, uncertain = true),
    HOSTILE('H', "Hostile", Identity.HOSTILE),
    EXERCISE_PENDING('G', "Exercise pending", Identity.UNKNOWN, uncertain = true, exercise = true),
    EXERCISE_UNKNOWN('W', "Exercise unknown", Identity.UNKNOWN, exercise = true),
    EXERCISE_ASSUMED_FRIEND('M', "Exercise assumed friend", Identity.FRIEND, uncertain = true, exercise = true),
    EXERCISE_FRIEND('D', "Exercise friend", Identity.FRIEND, exercise = true),
    EXERCISE_NEUTRAL('L', "Exercise neutral", Identity.NEUTRAL, exercise = true),
    JOKER('J', "Joker", Identity.HOSTILE, exercise = true),
    FAKER('K', "Faker", Identity.HOSTILE, exercise = true)
}

/**
 * A 15 character MIL-STD-2525C symbol identification code.
 *
 * Positions: 1 coding scheme, 2 affiliation, 3 battle dimension (or category),
 * 4 status, 5 to 10 function, 11 and 12 modifiers, 13 and 14 country, 15 order
 * of battle.
 */
class Sidc private constructor(val code: String) {
    val scheme: Char get() = code[0]
    val affiliation: Affiliation
        get() = Affiliation.entries.firstOrNull { it.code == code[1] } ?: Affiliation.UNKNOWN
    val dimensionCode: Char get() = code[2]
    val dimension: Dimension
        get() = Dimension.entries.firstOrNull { it.code == code[2] } ?: Dimension.UNKNOWN
    val status: Status get() = Status.entries.firstOrNull { it.code == code[3] } ?: Status.PRESENT
    val function: String get() = code.substring(4, 10)
    val modifier: Char get() = code[10]
    /** The two letter country code, or blank when the code carries none. */
    val country: String get() = code.substring(12, 14).takeIf { pair -> pair.all { it in 'A'..'Z' } }.orEmpty()
    val orderOfBattle: OrderOfBattle? get() = OrderOfBattle.entries.firstOrNull { it.code == code[14] }

    val isWarfighting get() = scheme == WARFIGHTING
    val isTacticalGraphic get() = scheme == TACTICAL_GRAPHIC
    val isStability get() = scheme == STABILITY
    val isSignals get() = scheme == SIGNALS

    /** Position 12 names an echelon unless position 11 marks an installation or mobility. */
    val echelon: Echelon?
        get() = if (modifier in "HMN") null else Echelon.entries.firstOrNull { it.code == code[11] }
    val headquarters get() = modifier in "ABCD"
    val taskForce get() = modifier in "BDEG"
    val feintDummy get() = modifier in "CDFG"
    val installation get() = modifier == 'H' || (isWarfighting && dimension == Dimension.GROUND && function[0] == 'I')

    val mobility: Mobility? get() = code.substring(10, 12).let { pair -> Mobility.entries.firstOrNull { it.code == pair } }

    /** Ground equipment is the part of the standard that takes a mobility indicator. */
    val isGroundEquipment get() = isWarfighting && dimension == Dimension.GROUND && function[0] == 'E'

    val anticipated get() = status == Status.ANTICIPATED

    /** Mobility shares positions 11 and 12 with the unit modifiers, so setting one clears the other. */
    fun withMobility(mobility: Mobility?): Sidc {
        if (mobility == null && modifier !in "MN") return this
        val chars = code.toCharArray()
        chars[10] = mobility?.code?.get(0) ?: '-'
        chars[11] = mobility?.code?.get(1) ?: '-'
        return Sidc(String(chars))
    }

    /** Sets positions 13 and 14. Anything but two letters clears them. */
    fun withCountry(country: String): Sidc {
        val text = country.trim().uppercase(Locale.ROOT)
        val pair = if (text.length == 2 && text.all { it in 'A'..'Z' }) text else "--"
        return Sidc(code.substring(0, 12) + pair + code.substring(14))
    }

    fun withOrderOfBattle(order: OrderOfBattle?): Sidc = Sidc(code.substring(0, 14) + (order?.code ?: '-'))

    fun with(
        affiliation: Affiliation = this.affiliation,
        status: Status = this.status,
        echelon: Echelon? = this.echelon,
        headquarters: Boolean = this.headquarters,
        taskForce: Boolean = this.taskForce,
        feintDummy: Boolean = this.feintDummy
    ): Sidc {
        val chars = code.toCharArray()
        chars[1] = affiliation.code
        chars[3] = status.code
        if (modifier !in "HMN") {
            chars[10] = MODIFIERS.getValue(Triple(headquarters, taskForce, feintDummy))
            chars[11] = echelon?.code ?: '-'
        }
        return Sidc(String(chars))
    }

    override fun equals(other: Any?) = other is Sidc && other.code == code
    override fun hashCode() = code.hashCode()
    override fun toString() = code

    companion object {
        const val WARFIGHTING = 'S'
        const val TACTICAL_GRAPHIC = 'G'
        const val STABILITY = 'O'
        const val EMERGENCY = 'E'
        const val SIGNALS = 'I'
        const val LENGTH = 15

        // Keyed by headquarters, task force, feint or dummy.
        private val MODIFIERS = mapOf(
            Triple(false, false, false) to '-',
            Triple(true, false, false) to 'A',
            Triple(true, true, false) to 'B',
            Triple(true, false, true) to 'C',
            Triple(true, true, true) to 'D',
            Triple(false, true, false) to 'E',
            Triple(false, false, true) to 'F',
            Triple(false, true, true) to 'G'
        )

        /**
         * Accepts codes of 10 to 15 characters, pads short ones, and treats
         * the `*` wildcard used in the standard's tables as an unset position.
         */
        fun parse(raw: String): Sidc {
            val text = raw.trim().uppercase(Locale.ROOT).replace('*', '-')
            require(text.length in 10..LENGTH) { "A symbol code has 10 to 15 characters." }
            require(text.all { it == '-' || it in 'A'..'Z' || it in '0'..'9' }) {
                "A symbol code uses letters, digits, and dashes."
            }
            require(text[0] in 'A'..'Z') { "A symbol code starts with its coding scheme letter." }
            return Sidc(text.padEnd(LENGTH, '-'))
        }

        fun parseOrNull(raw: String): Sidc? = runCatching { parse(raw) }.getOrNull()

        fun of(scheme: Char, affiliation: Affiliation, dimension: Char, status: Status, function: String): Sidc =
            parse("$scheme${affiliation.code}$dimension${status.code}${function.padEnd(6, '-')}")
    }
}
