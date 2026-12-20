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

    fun bowTie() = fill { polyline(60f, 85f, 100f, 100f, 140f, 85f, 140f, 115f, 100f, 100f, 60f, 115f).close() }

    fun arrowUp(top: Float = 62f, bottom: Float = 138f) {
        line(100f, top, 100f, bottom)
        stroke { polyline(88f, top + 14f, 100f, top, 112f, top + 14f) }
    }

    fun airborne() = stroke {
        move(75f, 140f)
        cubic(75f, 125f, 100f, 125f, 100f, 140f)
        cubic(100f, 125f, 125f, 125f, 125f, 140f)
    }

    fun arctic() = stroke {
        move(115f, 125f)
        cubic(125f, 125f, 125f, 135f, 115f, 135f)
        line(85f, 135f)
        cubic(75f, 135f, 75f, 125f, 85f, 125f)
    }

    fun airDefense() = stroke {
        move(frame.bottomLeft.first, frame.bottomLeft.second)
        cubic(frame.bottomLeft.first + 10f, frame.bottomLeft.second - 45f,
            frame.bottomRight.first - 10f, frame.bottomRight.second - 45f,
            frame.bottomRight.first, frame.bottomRight.second)
    }

    fun missile() {
        stroke {
            move(90f, 120f)
            line(90f, 90f)
            cubic(90f, 80f, 110f, 80f, 110f, 90f)
            line(110f, 120f)
        }
        line(100f, 83f, 100f, 120f)
    }

    /** The spoked wheel of transportation. */
    fun wheel() {
        stroke { circle(100f, 100f, 18.5f) }
        line(100f, 82f, 100f, 118f)
        line(83f, 91f, 117f, 109f)
        line(83f, 109f, 117f, 91f)
    }

    /** The funnel of fuel supply. */
    fun funnel() = stroke { polyline(100f, 120f, 100f, 100f, 85f, 80f, 115f, 80f, 100f, 100f) }

    /** The swept wing of an unmanned aircraft. */
    fun unmannedWing() = fill { polyline(60f, 84f, 100f, 104f, 140f, 84f, 140f, 92f, 100f, 117f, 60f, 92f).close() }

    /** A stick figure centered on [x]. */
    fun person(x: Float) {
        stroke { circle(x, 90f, 7.5f) }
        line(x, 97.5f, x, 122f)
        line(x - 10f, 102f, x + 10f, 102f)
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
 * The catalog is a working set, not the whole standard: a code it does not
 * list falls back to its nearest listed parent in the function hierarchy.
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
            fill { polyline(87f, 142f, 97f, 122f, 102f, 132f, 105f, 127f, 113f, 142f).close() }
        }
        unit("UCIC", "Infantry, arctic") { infantry(); arctic() }
        unit("UCIA", "Infantry, airborne") { infantry(); airborne() }
        unit("UCA", "Armor") { armor() }
        unit("UCAT", "Armor, tracked") { armor() }
        unit("UCATA", "Armor, tracked, airborne") { armor(); airborne() }
        unit("UCAW", "Armor, wheeled") {
            stroke {
                move(120f, 80f)
                cubic(145f, 80f, 145f, 110f, 120f, 110f)
                line(80f, 110f)
                cubic(55f, 110f, 55f, 80f, 80f, 80f)
                close()
            }
            listOf(70f, 100f, 130f).forEach { x -> stroke { circle(x, 115f, 5f) } }
        }
        unit("UCAA", "Anti-armor") {
            stroke {
                move(frame.bottomLeft.first, frame.bottomLeft.second)
                line(100f, frame.box.top + 2f)
                line(frame.bottomRight.first, frame.bottomRight.second)
            }
        }
        unit("UCR", "Reconnaissance") { reconnaissance() }
        unit("UCRC", "Reconnaissance, arctic") { reconnaissance(); arctic() }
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
        unit("UCD", "Air defense") { airDefense() }
        unit("UCDM", "Air defense, missile") { airDefense(); missile() }
        unit("UCE", "Engineer") {
            stroke { polyline(60f, 120f, 60f, 80f, 140f, 80f, 140f, 120f) }
            line(100f, 80f, 100f, 120f)
        }
        unit("UCV", "Aviation") { bowTie() }
        unit("UCVR", "Aviation, rotary wing") { bowTie(); line(100f, 100f, 100f, 140f) }
        unit("UCVF", "Aviation, fixed wing") {
            fill {
                move(100f, 100f)
                line(130f, 88f)
                cubic(145f, 88f, 145f, 112f, 130f, 112f)
                line(100f, 100f)
                line(70f, 112f)
                cubic(55f, 112f, 55f, 88f, 70f, 88f)
                close()
            }
        }
        unit("UCVU", "Aviation, unmanned aircraft") { unmannedWing() }
        unit("UCM", "Missile, surface to surface") { missile() }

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
        unit("UUL", "Law enforcement") {
            // A shield with a scalloped top, holding the letters.
            stroke {
                move(65f, 71f)
                cubic(77f, 84f, 88f, 84f, 100f, 71f)
                cubic(112f, 84f, 123f, 84f, 135f, 71f)
                cubic(129f, 96f, 146f, 123f, 100f, 140f)
                cubic(54f, 123f, 71f, 96f, 65f, 71f)
            }
            text("MP")
        }
        unit("UUA", "Chemical, biological, radiological, nuclear") {
            // Two crossed retorts, bulbs at the top.
            stroke { move(74f, 120f); cubic(74f, 105f, 87f, 87f, 139f, 84f) }
            stroke { move(126f, 120f); cubic(126f, 105f, 113f, 87f, 61f, 84f) }
            fill { circle(65f, 90f, 6f) }
            fill { circle(135f, 90f, 6f) }
        }
        unit("US", "Combat service support") {}
        unit("USM", "Medical") {
            line(100f, frame.box.top, 100f, frame.box.bottom)
            horizontal(100f)
        }
        unit("USS", "Supply") { horizontal(120f) }
        unit("USS3", "Supply, class III (fuel)") { horizontal(120f); funnel() }
        unit("USS5", "Supply, class V (ammunition)") {
            horizontal(120f)
            stroke { move(90f, 115f); line(90f, 90f); cubic(90f, 80f, 110f, 80f, 110f, 90f); line(110f, 115f) }
            line(85f, 115f, 115f, 115f)
        }
        unit("UST", "Transportation") { wheel() }
        unit("USX", "Maintenance") {
            line(75f, 100f, 125f, 100f)
            stroke { move(62f, 85f); cubic(80f, 88f, 80f, 112f, 62f, 115f) }
            stroke { move(138f, 85f); cubic(120f, 88f, 120f, 112f, 138f, 115f) }
        }
        unit("USA", "Administrative") { text("ADM") }

        // Ground equipment. Weapon icons use the standard's arrow convention.
        equipment("E", "Equipment") {}
        equipment("EWR", "Rifle or automatic weapon") { arrowUp() }
        equipment("EWRH", "Heavy machine gun") {
            arrowUp(60f, 140f)
            crossBar(90f); crossBar(100f); crossBar(110f)
        }
        equipment("EWZ", "Grenade launcher") {
            arrowUp(60f, 140f)
            stroke { circle(100f, 90f, 10f) }
        }
        equipment("EWO", "Mortar") {
            stroke { circle(100f, 130f, 10f) }
            arrowUp(60f, 120f)
        }
        equipment("EWH", "Howitzer") {
            stroke { circle(100f, 130f, 10f) }
            line(100f, 60f, 100f, 120f)
            line(85f, 80f, 85f, 120f)
            line(115f, 80f, 115f, 120f)
        }
        equipment("EWM", "Missile launcher") {
            stroke {
                move(85f, 140f)
                line(85f, 75f)
                cubic(85f, 55f, 115f, 55f, 115f, 75f)
                line(115f, 140f)
            }
            line(100f, 60f, 100f, 140f)
        }
        equipment("EWS", "Single rocket launcher") {
            line(100f, 70f, 100f, 140f)
            stroke { polyline(85f, 75f, 100f, 60f, 115f, 75f) }
            stroke { polyline(85f, 85f, 100f, 70f, 115f, 85f) }
        }
        equipment("EWT", "Antitank rocket launcher") {
            line(100f, 70f, 100f, 125f)
            stroke { polyline(85f, 75f, 100f, 60f, 115f, 75f) }
            stroke { polyline(85f, 85f, 100f, 70f, 115f, 85f) }
            stroke { polyline(85f, 140f, 100f, 125f, 115f, 140f) }
        }
        equipment("EWX", "Multiple rocket launcher") {
            line(100f, 70f, 100f, 140f)
            stroke { polyline(85f, 75f, 100f, 60f, 115f, 75f) }
            stroke { polyline(85f, 85f, 100f, 70f, 115f, 85f) }
            line(85f, 90f, 85f, 130f)
            line(115f, 90f, 115f, 130f)
        }
        equipment("EVA", "Armored vehicle") { armor() }
        equipment("EVAT", "Tank") {
            line(70f, 80f, 130f, 80f)
            line(70f, 120f, 130f, 120f)
            line(70f, 70f, 70f, 130f)
            line(130f, 70f, 130f, 130f)
        }
        equipment("EVAA", "Armored personnel carrier") {
            stroke { polyline(70f, 80f, 100f, 70f, 130f, 80f) }
            stroke { polyline(70f, 70f, 70f, 130f, 130f, 130f, 130f, 70f) }
        }
        equipment("EVAI", "Infantry fighting vehicle") {
            stroke { polyline(70f, 100f, 100f, 70f, 130f, 100f, 100f, 130f).close() }
            line(70f, 70f, 70f, 130f)
            line(130f, 70f, 130f, 130f)
        }
        equipment("EVU", "Utility vehicle") {
            stroke {
                move(70f, 65f)
                cubic(70f, 80f, 130f, 80f, 130f, 65f)
                line(130f, 130f)
                line(70f, 130f)
                close()
            }
        }
        equipment("EVE", "Engineer vehicle") {
            armor()
            stroke { polyline(78f, 112f, 78f, 90f, 122f, 90f, 122f, 112f) }
            line(100f, 90f, 100f, 106f)
        }
        equipment("ESR", "Radar") {
            stroke { move(70f, 70f); cubic(70f, 105f, 85f, 120f, 120f, 120f) }
            stroke { polyline(72f, 95f, 102f, 70f, 102f, 95f, 132f, 70f) }
        }
        equipment("EXI", "Improvised explosive device") { text("IED") }

        // Installations.
        installation("I", "Installation") {}
        installation("IB", "Military base or facility") {
            line(75f, 85f, 125f, 115f)
            line(75f, 115f, 125f, 85f)
        }
        installation("IBA", "Airport or airbase") {
            wheel()
            line(80f, 70f, 120f, 70f)
            line(80f, 80f, 105f, 55f)
        }
        installation("IG", "Government leadership") { text("GOV") }
        installation("IMF", "Nuclear energy facility") {
            // The three blades of the radiation sign.
            listOf(-90.0, 30.0, 150.0).forEach { middle ->
                stroke {
                    move(100f, 101f)
                    for (step in -2..2) {
                        val angle = Math.toRadians(middle + step * 15.0)
                        line(100f + 20f * Math.cos(angle).toFloat(), 101f + 20f * Math.sin(angle).toFloat())
                    }
                    close()
                }
            }
        }
        installation("IXH", "Hospital") {
            line(100f, frame.box.top, 100f, frame.box.bottom)
            horizontal(100f)
            line(70f, 90f, 70f, 110f)
            line(130f, 90f, 130f, 110f)
        }
        installation("IT", "Transportation facility") { wheel() }
        installation("IRP", "Petroleum facility") { funnel() }

        // Air tracks. The standard marks most of these with a letter.
        air("", "Air track") {}
        air("MF", "Military fixed wing") {
            fill {
                polyline(100f, 58f, 104f, 80f, 140f, 116f, 138f, 121f, 104f, 98f, 103f, 128f, 112f, 137f, 112f, 141f,
                    100f, 137f, 88f, 141f, 88f, 137f, 97f, 128f, 96f, 98f, 62f, 121f, 60f, 116f, 96f, 80f).close()
            }
        }
        air("MFF", "Fighter") { text("F") }
        air("MFB", "Bomber") { text("B") }
        air("MFA", "Attack") { text("A") }
        air("MFC", "Cargo airlift") { text("C") }
        air("MFK", "Tanker") { text("K") }
        air("MFR", "Reconnaissance") { text("R") }
        air("MFP", "Patrol") { text("P") }
        air("MFU", "Utility") { text("U") }
        air("MFJ", "Electronic countermeasures") { text("J") }
        air("MFD", "Airborne command post") { text("D") }
        air("MFQ", "Drone or unmanned aircraft") { unmannedWing() }
        air("MH", "Military rotary wing") { bowTie() }
        air("MHA", "Attack helicopter") { bowTie(); smallText("A", cy + 44f) }
        air("MHU", "Utility helicopter") { bowTie(); smallText("U", cy + 44f) }
        air("MHC", "Cargo helicopter") { bowTie(); smallText("C", cy + 44f) }
        air("CF", "Civil fixed wing") {
            stroke {
                polyline(62f, 80f, 92f, 80f, 92f, 70f, 108f, 70f, 108f, 80f, 138f, 80f, 138f, 95f, 108f, 95f,
                    108f, 120f, 118f, 120f, 118f, 125f, 82f, 125f, 82f, 120f, 92f, 120f, 92f, 95f, 62f, 95f).close()
            }
        }

        // Sea surface tracks.
        sea("", "Sea surface track") {}
        sea("C", "Combatant") {}
        sea("CLCV", "Carrier") {
            fill { polyline(80f, 100f, 100f, 120f, 120f, 100f, 100f, 100f, 100f, 80f, 80f, 80f).close() }
        }
        sea("CLBB", "Battleship") { text("BB") }
        sea("CLCC", "Cruiser") { text("CC") }
        sea("CLDD", "Destroyer") { text("DD") }
        sea("CLFF", "Frigate or corvette") { text("FF") }
        sea("CA", "Amphibious warfare ship") {
            fill { polyline(100f, 120f, 80f, 100f, 90f, 100f, 90f, 80f, 110f, 80f, 110f, 100f, 120f, 100f).close() }
        }
        sea("N", "Noncombatant") {
            fill { polyline(80f, 100f, 80f, 80f, 120f, 80f, 120f, 100f, 135f, 100f, 135f, 120f, 65f, 120f, 65f, 100f).close() }
        }
        sea("XM", "Merchant") {
            stroke { polyline(75f, 100f, 75f, 65f, 125f, 65f, 125f, 100f, 145f, 100f, 130f, 135f, 70f, 135f, 55f, 100f).close() }
        }

        // Subsurface tracks.
        sub("", "Subsurface track") {}
        sub("S", "Submarine") {
            fill { polyline(75f, 85f, 125f, 85f, 140f, 100f, 125f, 115f, 75f, 115f, 60f, 100f).close() }
        }
        sub("SN", "Submarine, nuclear propulsion") {
            fill { polyline(75f, 110f, 65f, 100f, 75f, 90f, 75f, 80f, 125f, 80f, 125f, 90f, 135f, 100f, 125f, 110f).close() }
        }
        sub("SC", "Submarine, conventional propulsion") {
            fill {
                polyline(75f, 110f, 65f, 100f, 75f, 90f, 95f, 90f, 95f, 80f, 105f, 80f, 105f, 90f, 125f, 90f,
                    135f, 100f, 125f, 110f).close()
            }
        }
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
        sof("GR", "Ranger") { infantry(); smallText("R", 84f); airborne() }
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
        activity('V', "Y", "Booby trap") {
            stroke { polyline(85f, 105f, 100f, 80f, 115f, 105f) }
            stroke { move(80f, 110f); cubic(80f, 100f, 120f, 100f, 120f, 110f); cubic(120f, 120f, 80f, 120f, 80f, 110f); close() }
        }
        activity('V', "D", "Drive-by shooting") {
            arrowUp(80f, 110f)
            line(85f, 110f, 115f, 110f)
            stroke { circle(85f, 115f, 5f) }
            stroke { circle(115f, 115f, 5f) }
        }
        activity('V', "S", "Sniping") {
            arrowUp(80f, 120f)
            smallText("S", 73f)
        }
        activity('V', "P", "Poisoning") {
            stroke { circle(100f, 95f, 15f) }
            line(70f, 105f, 130f, 120f)
            line(70f, 120f, 130f, 105f)
        }
        activity('O', "P", "Patrolling") {
            // An arrow out, an arrow back, and the patrol's flag.
            line(60f, 105f, 100f, 105f)
            stroke { polyline(75f, 95f, 60f, 105f, 75f, 115f) }
            stroke { polyline(100f, 105f, 85f, 90f, 125f, 90f) }
            stroke { move(131f, 97f); line(131f, 83f); line(136f, 83f); cubic(140f, 83f, 140f, 90f, 136f, 90f); line(131f, 90f) }
        }
        activity('O', "D", "Demonstration") { text("MASS") }
        activity('O', "K", "Kidnapping") { person(100f); smallText("K", 76f) }
        activity('O', "H", "Hijacking") { text("H") }
        activity('O', "Y", "Psychological operations") {
            // A loudspeaker.
            fill { polyline(110f, 80f, 100f, 90f, 70f, 90f, 70f, 110f, 100f, 110f, 110f, 120f).close() }
            listOf(85f, 95f, 105f, 115f).forEach { y -> line(110f, y, 120f, y) }
        }
        activity('I', "R", "Refugees") { person(75f); person(100f); person(125f) }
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
