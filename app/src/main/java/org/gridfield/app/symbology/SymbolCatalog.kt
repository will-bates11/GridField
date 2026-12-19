package org.gridfield.app.symbology

/** Draws a function icon inside a frame. */
class IconBuilder(val frame: Frame) {
    val elements = mutableListOf<Element>()
    private val ink = SymbolDrawing.BLACK

    val cx = 100f
    /** Open frames sit off center, so icons are placed on the frame's own middle. */
    val cy: Float = when (frame.shape) {
        FrameShape.OPEN_BOTTOM -> 105f
        FrameShape.OPEN_TOP -> 95f
        else -> 100f
    }

    fun stroke(width: Float = SymbolDrawing.STROKE, block: PathBuilder.() -> Unit) {
        elements += Element.Shape(path(block), stroke = ink, strokeWidth = width)
    }

    fun fill(block: PathBuilder.() -> Unit) {
        elements += Element.Shape(path(block), fill = ink, stroke = ink, strokeWidth = 2f)
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = stroke { move(x1, y1); line(x2, y2) }

    /** Text icons shrink as they get longer so they stay inside the frame. */
    fun text(value: String, dy: Float = 0f) {
        val size = when (value.length) {
            1, 2 -> 42f
            3 -> 36f
            4 -> 29f
            else -> 23f
        }
        elements += Element.Label(value, cx, cy + dy + size * 0.35f, size)
    }

    fun smallText(value: String, y: Float) {
        elements += Element.Label(value, cx, y, 22f)
    }

    // Shared pieces of the ground unit icons.

    fun infantry() {
        line(frame.topLeft.first, frame.topLeft.second, frame.bottomRight.first, frame.bottomRight.second)
        line(frame.topRight.first, frame.topRight.second, frame.bottomLeft.first, frame.bottomLeft.second)
    }

    fun armor() = stroke {
        move(125f, 80f)
        cubic(150f, 80f, 150f, 120f, 125f, 120f)
        line(75f, 120f)
        cubic(50f, 120f, 50f, 80f, 75f, 80f)
        close()
    }

    fun reconnaissance() =
        line(frame.bottomLeft.first, frame.bottomLeft.second, frame.topRight.first, frame.topRight.second)

    fun artillery() = fill { circle(100f, 100f, 15f) }

    fun bowTie() = stroke { polyline(60f, 80f, 140f, 120f, 140f, 80f, 60f, 120f).close() }

    fun arrowUp(top: Float = 62f, bottom: Float = 138f) {
        line(100f, top, 100f, bottom)
        stroke { polyline(88f, top + 14f, 100f, top, 112f, top + 14f) }
    }

    fun crossBar(y: Float) = line(86f, y, 114f, y)

    fun horizontal(y: Float) {
        val (left, right) = frame.chord(y)
        line(left, y, right, y)
    }
}

enum class SymbolGroup(val title: String) {
    GROUND_UNIT("Ground units"),
    GROUND_EQUIPMENT("Ground equipment"),
    INSTALLATION("Installations"),
    AIR("Air"),
    SEA("Sea surface"),
    SUBSURFACE("Subsurface"),
    SOF("Special operations"),
    ACTIVITY("Activities")
}

/** One point symbol the app can draw: where it sits in the 2525C hierarchy and its icon. */
class SymbolDef(
    val scheme: Char,
    /** Battle dimension, or the category letter for stability operations symbols. */
    val dimension: Char,
    function: String,
    val name: String,
    val group: SymbolGroup,
    val icon: IconBuilder.() -> Unit
) {
    val function: String = function.padEnd(6, '-')
    val key get() = "$scheme$dimension$function"

    fun sidc(affiliation: Affiliation, status: Status = Status.PRESENT): Sidc =
        Sidc.of(scheme, affiliation, dimension, status, function)
}

/**
 * The supported subset of MIL-STD-2525C point symbols. The frames, colors, and
 * modifiers follow the standard.
 *
 * TODO(#11): several equipment, aviation, and activity icons are simplified
 * drawings of the standard's pictographs, and unlisted codes fall back to
 * their nearest listed parent.
 */

object SymbolCatalog {
    private val S = Sidc.WARFIGHTING
    private val O = Sidc.STABILITY

    val symbols: List<SymbolDef> = buildList {
        fun unit(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'G', function, name, SymbolGroup.GROUND_UNIT, icon))
        fun equipment(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'G', function, name, SymbolGroup.GROUND_EQUIPMENT, icon))
        fun installation(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'G', function, name, SymbolGroup.INSTALLATION, icon))
        fun air(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'A', function, name, SymbolGroup.AIR, icon))
        fun sea(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'S', function, name, SymbolGroup.SEA, icon))
        fun sub(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'U', function, name, SymbolGroup.SUBSURFACE, icon))
        fun sof(function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(S, 'F', function, name, SymbolGroup.SOF, icon))
        fun activity(category: Char, function: String, name: String, icon: IconBuilder.() -> Unit) =
            add(SymbolDef(O, category, function, name, SymbolGroup.ACTIVITY, icon))

        // Ground units: combat.
        unit("U", "Unit") {}
        unit("UC", "Combat") {}
        unit("UCI", "Infantry") { infantry() }
        unit("UCIL", "Infantry, light") { infantry(); smallText("L", 143f) }
        unit("UCIM", "Infantry, motorized") { infantry(); line(100f, frame.box.top, 100f, frame.box.bottom) }
        unit("UCIZ", "Infantry, mechanized") { infantry(); armor() }
        unit("UCIO", "Infantry, mountain") {
            infantry()
            fill { polyline(85f, 142f, 100f, 120f, 115f, 142f).close() }
        }
        unit("UCIA", "Infantry, airborne") {
            infantry()
            stroke {
                move(75f, 140f)
                cubic(75f, 125f, 100f, 125f, 100f, 140f)
                cubic(100f, 125f, 125f, 125f, 125f, 140f)
            }
        }
        unit("UCA", "Armor") { armor() }
        unit("UCAA", "Anti-armor") {
            stroke {
                move(frame.bottomLeft.first, frame.bottomLeft.second)
                line(100f, frame.box.top + 2f)
                line(frame.bottomRight.first, frame.bottomRight.second)
            }
        }
        unit("UCR", "Reconnaissance") { reconnaissance() }
        unit("UCRVA", "Reconnaissance, armored cavalry") { reconnaissance(); armor() }
        unit("UCF", "Field artillery") { artillery() }
        unit("UCFHE", "Field artillery, self-propelled") { artillery(); armor() }
        unit("UCFR", "Rocket artillery") {
            artillery()
            stroke { polyline(85f, 75f, 100f, 60f, 115f, 75f) }
            stroke { polyline(85f, 87f, 100f, 72f, 115f, 87f) }
        }
        unit("UCFM", "Mortar") {
            stroke { circle(100f, 125f, 10f) }
            arrowUp(60f, 115f)
        }
        unit("UCD", "Air defense") {
            stroke {
                move(frame.bottomLeft.first, frame.bottomLeft.second)
                cubic(frame.bottomLeft.first + 10f, frame.bottomLeft.second - 45f,
                    frame.bottomRight.first - 10f, frame.bottomRight.second - 45f,
                    frame.bottomRight.first, frame.bottomRight.second)
            }
        }
        unit("UCE", "Engineer") {
            stroke { polyline(60f, 120f, 60f, 80f, 140f, 80f, 140f, 120f) }
            line(100f, 80f, 100f, 120f)
        }
        unit("UCV", "Aviation") { bowTie() }
        unit("UCVR", "Aviation, rotary wing") { bowTie(); line(100f, 80f, 100f, 120f) }
        unit("UCVF", "Aviation, fixed wing") {
            stroke {
                move(60f, 85f)
                cubic(80f, 85f, 90f, 100f, 100f, 100f)
                cubic(110f, 100f, 120f, 85f, 140f, 85f)
                line(140f, 115f)
                cubic(120f, 115f, 110f, 100f, 100f, 100f)
                cubic(90f, 100f, 80f, 115f, 60f, 115f)
                close()
            }
        }
        unit("UCM", "Missile, surface to surface") {
            stroke {
                move(90f, 135f)
                line(90f, 80f)
                cubic(90f, 60f, 110f, 60f, 110f, 80f)
                line(110f, 135f)
            }
        }

        // Ground units: combat support and service support.
        unit("UU", "Combat support") {}
        unit("UUS", "Signal") {
            stroke {
                move(frame.topLeft.first, frame.topLeft.second)
                line(100f, 120f)
                line(100f, 80f)
                line(frame.bottomRight.first, frame.bottomRight.second)
            }
        }
        unit("UUM", "Military intelligence") { text("MI") }
        unit("UUL", "Law enforcement") { text("MP") }
        unit("UUA", "Chemical, biological, radiological, nuclear") {
            stroke {
                move(80f, 125f)
                cubic(80f, 95f, 120f, 95f, 128f, 78f)
            }
            stroke {
                move(120f, 125f)
                cubic(120f, 95f, 80f, 95f, 72f, 78f)
            }
            fill { circle(80f, 128f, 5f) }
            fill { circle(120f, 128f, 5f) }
        }
        unit("US", "Combat service support") {}
        unit("USM", "Medical") {
            line(100f, frame.box.top, 100f, frame.box.bottom)
            horizontal(100f)
        }
        unit("USS", "Supply") { horizontal(125f) }
        unit("UST", "Transportation") {
            stroke { circle(100f, 100f, 28f) }
            line(100f, 72f, 100f, 128f)
            line(72f, 100f, 128f, 100f)
            line(80f, 80f, 120f, 120f)
            line(80f, 120f, 120f, 80f)
        }
        unit("USX", "Maintenance") {
            line(75f, 100f, 125f, 100f)
            stroke { move(62f, 85f); cubic(80f, 88f, 80f, 112f, 62f, 115f) }
            stroke { move(138f, 85f); cubic(120f, 88f, 120f, 112f, 138f, 115f) }
        }
        unit("USA", "Administrative") { text("ADM") }

        // Ground equipment. Weapon icons use the standard's arrow convention.
        equipment("E", "Equipment") {}
        equipment("EWR", "Rifle or automatic weapon") { arrowUp() }
        equipment("EWRH", "Heavy machine gun") { arrowUp(); crossBar(118f); crossBar(128f) }
        equipment("EWO", "Mortar") {
            stroke { circle(100f, 128f, 10f) }
            arrowUp(62f, 118f)
        }
        equipment("EWH", "Howitzer") {
            stroke { circle(100f, 128f, 10f) }
            line(100f, 62f, 100f, 118f)
        }
        equipment("EWM", "Missile launcher") {
            stroke {
                move(88f, 138f)
                line(88f, 82f)
                cubic(88f, 58f, 112f, 58f, 112f, 82f)
                line(112f, 138f)
            }
        }
        equipment("EWX", "Multiple rocket launcher") {
            line(100f, 80f, 100f, 138f)
            stroke { polyline(86f, 76f, 100f, 60f, 114f, 76f) }
            stroke { polyline(86f, 92f, 100f, 76f, 114f, 92f) }
        }
        equipment("EVA", "Armored vehicle") { armor() }
        equipment("EVAT", "Tank") { armor(); line(100f, 80f, 100f, 120f) }
        equipment("EVAA", "Armored personnel carrier") { armor(); line(60f, 100f, 140f, 100f) }
        equipment("EVAI", "Infantry fighting vehicle") {
            armor()
            line(68f, 84f, 132f, 116f)
            line(68f, 116f, 132f, 84f)
        }
        equipment("EVU", "Utility vehicle") {
            stroke { rect(65f, 85f, 135f, 110f) }
            stroke { circle(80f, 118f, 7f) }
            stroke { circle(120f, 118f, 7f) }
        }
        equipment("EVE", "Engineer vehicle") {
            stroke { polyline(65f, 118f, 65f, 85f, 135f, 85f, 135f, 118f) }
            line(100f, 85f, 100f, 118f)
        }
        equipment("ESR", "Radar") {
            stroke { move(72f, 80f); cubic(72f, 125f, 100f, 128f, 128f, 128f) }
            stroke { polyline(84f, 116f, 106f, 92f, 106f, 104f, 128f, 80f) }
        }
        equipment("EXI", "Improvised explosive device") { text("IED") }

        // Installations.
        installation("I", "Installation") {}
        installation("IB", "Military base or facility") { text("BASE") }
        installation("IBA", "Airport or airbase") {
            line(70f, 122f, 130f, 78f)
            line(70f, 78f, 130f, 122f)
            line(100f, 70f, 100f, 130f)
        }
        installation("IG", "Government leadership") { text("GOV") }
        installation("IMF", "Medical facility") {
            line(100f, 72f, 100f, 128f)
            line(72f, 100f, 128f, 100f)
        }
        installation("IRP", "Petroleum facility") { text("POL") }

        // Air tracks. The standard marks most of these with a letter.
        air("", "Air track") {}
        air("MF", "Military fixed wing") { text("MIL") }
        air("MFF", "Fighter") { text("F") }
        air("MFB", "Bomber") { text("B") }
        air("MFA", "Attack") { text("A") }
        air("MFC", "Cargo airlift") { text("C") }
        air("MFK", "Tanker") { text("K") }
        air("MFR", "Reconnaissance") { text("R") }
        air("MFQ", "Drone or unmanned aircraft") { text("UAV") }
        air("MH", "Military rotary wing") { bowTie() }
        air("MHA", "Attack helicopter") { bowTie(); smallText("A", cy + 44f) }
        air("MHU", "Utility helicopter") { bowTie(); smallText("U", cy + 44f) }
        air("MHC", "Cargo helicopter") { bowTie(); smallText("C", cy + 44f) }
        air("CF", "Civil fixed wing") { text("CIV") }

        // Sea surface tracks.
        sea("", "Sea surface track") {}
        sea("C", "Combatant") {}
        sea("CLCV", "Carrier") { text("CV") }
        sea("CLBB", "Battleship") { text("BB") }
        sea("CLCC", "Cruiser") { text("CG") }
        sea("CLDD", "Destroyer") { text("DD") }
        sea("CLFF", "Frigate or corvette") { text("FF") }
        sea("N", "Noncombatant") {}
        sea("XM", "Merchant") { text("MER") }

        // Subsurface tracks.
        sub("", "Subsurface track") {}
        sub("S", "Submarine") { text("SUB") }
        sub("SN", "Submarine, nuclear propulsion") { text("SSN") }
        sub("SC", "Submarine, conventional propulsion") { text("SS") }
        sub("WM", "Sea mine") {
            fill { circle(100f, 100f, 16f) }
            line(100f, 72f, 100f, 128f)
            line(72f, 100f, 128f, 100f)
            line(80f, 80f, 120f, 120f)
            line(80f, 120f, 120f, 80f)
        }

        // Special operations forces.
        sof("", "Special operations forces") {}
        sof("GS", "Special forces") { text("SF") }
        sof("GR", "Ranger") { text("RGR") }
        sof("NS", "SEAL") { text("SEAL") }
        sof("GC", "Civil affairs") { text("CA") }

        // Stability operations activities, keyed by category then function.
        activity('V', "A", "Arson or fire") {
            stroke {
                move(100f, 68f)
                cubic(125f, 92f, 122f, 132f, 100f, 132f)
                cubic(78f, 132f, 75f, 105f, 90f, 92f)
                cubic(92f, 104f, 100f, 100f, 100f, 68f)
            }
        }
        activity('V', "B", "Bombing") { text("BOMB") }
        activity('V', "Y", "Booby trap") { text("BT") }
        activity('V', "D", "Drive-by shooting") { text("DBS") }
        activity('V', "S", "Sniping") { text("S") }
        activity('O', "P", "Patrolling") { text("P") }
        activity('O', "D", "Demonstration") { text("MASS") }
        activity('O', "K", "Kidnapping") { text("K") }
        activity('O', "H", "Hijacking") { text("H") }
        activity('O', "Y", "Psychological operations") { text("PSY") }
        activity('I', "R", "Refugees") { text("REF") }
        activity('I', "S", "Safe house") { text("SAFE") }
        activity('L', "B", "Black list location") { text("BLK") }
        activity('L', "G", "Gray list location") { text("GRAY") }
        activity('L', "W", "White list location") { text("WHT") }
    }

    private val byKey = symbols.associateBy(SymbolDef::key)

    data class Match(val def: SymbolDef, val exact: Boolean)

    /**
     * Finds the entry for a code. A function the catalog does not list falls
     * back to its nearest listed parent in the hierarchy, so an unlisted kind
     * of mechanized infantry still draws as mechanized infantry.
     */
    fun find(sidc: Sidc): Match? {
        if (!sidc.isWarfighting && !sidc.isStability) return null
        val prefix = "${sidc.scheme}${sidc.dimensionCode}"
        val function = sidc.function
        for (length in 6 downTo 0) {
            if (length < 6 && function[length] == '-') continue
            val key = prefix + function.take(length).padEnd(6, '-')
            byKey[key]?.let { return Match(it, exact = length == 6 || function.drop(length).all { c -> c == '-' }) }
        }
        return null
    }

    fun inGroup(group: SymbolGroup) = symbols.filter { it.group == group }
}
