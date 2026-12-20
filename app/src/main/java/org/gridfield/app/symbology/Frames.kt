package org.gridfield.app.symbology

import kotlin.math.abs
import kotlin.math.sqrt

enum class FrameShape { RECTANGLE, CIRCLE, DIAMOND, SQUARE, QUATREFOIL, OPEN_BOTTOM, OPEN_TOP }

/**
 * The frame for one identity and battle dimension. Icons that span the whole
 * frame (infantry, reconnaissance, signal) use [topLeft] through [bottomLeft]
 * and [chord] so they meet the frame's edge whatever its shape.
 */
class Frame(
    val shape: FrameShape,
    val identity: Identity,
    /** The drawn outline. Air and subsurface frames are left open on one side. */
    val outline: List<PathOp>,
    /** A closed version of [outline], used for the fill. */
    val area: List<PathOp>,
    val box: Bounds,
    val topLeft: Pair<Float, Float>,
    val topRight: Pair<Float, Float>,
    val bottomRight: Pair<Float, Float>,
    val bottomLeft: Pair<Float, Float>,
    /** The identity whose color fills the frame, which differs from the shape for joker and faker. */
    val fillIdentity: Identity = identity
) {
    val fill: Int get() = FILL.getValue(fillIdentity)

    private fun filledAs(other: Identity) =
        Frame(shape, identity, outline, area, box, topLeft, topRight, bottomRight, bottomLeft, other)

    /** The frame's horizontal extent at height [y]. */
    fun chord(y: Float): Pair<Float, Float> = when (shape) {
        FrameShape.CIRCLE -> {
            val r = (box.right - box.left) / 2
            val dy = (y - 100f).coerceIn(-r, r)
            val half = sqrt(r * r - dy * dy)
            100f - half to 100f + half
        }
        FrameShape.DIAMOND -> {
            val half = ((box.right - box.left) / 2 - abs(y - 100f)).coerceAtLeast(0f)
            100f - half to 100f + half
        }
        FrameShape.QUATREFOIL -> if (abs(y - 100f) <= 37f) 30f to 170f else 63f to 137f
        else -> box.left to box.right
    }

    companion object {
        private val FILL = mapOf(
            Identity.FRIEND to 0xFF80E0FF.toInt(),
            Identity.HOSTILE to 0xFFFF8080.toInt(),
            Identity.NEUTRAL to 0xFFAAFFAA.toInt(),
            Identity.UNKNOWN to 0xFFFFFF80.toInt()
        )

        /**
         * [family] is the frame set the symbol tables give for the code. The
         * warfighting scheme does not need it, as its battle dimension decides.
         */
        /** The outline colors of a sea mine's unfilled frame. */
        fun mineOutline(identity: Identity): Int = when (identity) {
            Identity.FRIEND -> 0xFF00FFFF.toInt()
            Identity.HOSTILE -> 0xFFFF0000.toInt()
            Identity.NEUTRAL -> 0xFF00FF00.toInt()
            Identity.UNKNOWN -> 0xFFFFFF00.toInt()
        }

        fun of(sidc: Sidc, family: FrameFamily? = null): Frame {
            // Joker and faker are friendly tracks acting as hostile for an exercise.
            // The standard draws them in the friendly frame with the hostile color.
            val disguised = sidc.affiliation == Affiliation.JOKER || sidc.affiliation == Affiliation.FAKER
            val identity = if (disguised) Identity.FRIEND else sidc.affiliation.identity
            return shaped(sidc, identity, family).let { if (disguised) it.filledAs(Identity.HOSTILE) else it }
        }

        private fun shaped(sidc: Sidc, identity: Identity, family: FrameFamily?): Frame {
            // Emergency management symbols mix units and equipment within one
            // category, so only the tables can say which frame each one takes.
            if (!sidc.isWarfighting && family != null) {
                return when (family) {
                    FrameFamily.AIR -> openBottom(identity)
                    FrameFamily.SUBSURFACE, FrameFamily.MINE -> openTop(identity)
                    FrameFamily.EQUIPMENT -> closed(identity, round = true)
                    FrameFamily.UNIT, FrameFamily.NONE -> closed(identity, round = false)
                }
            }
            val dimension = if (sidc.isWarfighting || sidc.isSignals) sidc.dimension else Dimension.GROUND
            return when (dimension) {

                Dimension.AIR, Dimension.SPACE -> openBottom(identity)
                Dimension.SUBSURFACE -> openTop(identity)
                Dimension.SEA_SURFACE -> closed(identity, round = true)
                // Ground equipment shares the sea surface frame. Units and
                // installations use the rectangle for a friend.
                Dimension.GROUND -> closed(identity, round = sidc.isWarfighting && sidc.function[0] == 'E')
                else -> closed(identity, round = false)
            }
        }

        private fun closed(identity: Identity, round: Boolean): Frame = when (identity) {
            Identity.FRIEND -> if (round) {
                val outline = path { circle(100f, 100f, 60f) }
                Frame(FrameShape.CIRCLE, identity, outline, outline, Bounds(40f, 40f, 160f, 160f),
                    57.6f to 57.6f, 142.4f to 57.6f, 142.4f to 142.4f, 57.6f to 142.4f)
            } else {
                val outline = path { rect(25f, 50f, 175f, 150f) }
                Frame(FrameShape.RECTANGLE, identity, outline, outline, Bounds(25f, 50f, 175f, 150f),
                    25f to 50f, 175f to 50f, 175f to 150f, 25f to 150f)
            }
            Identity.HOSTILE -> {
                val outline = path { polyline(100f, 28f, 172f, 100f, 100f, 172f, 28f, 100f).close() }
                Frame(FrameShape.DIAMOND, identity, outline, outline, Bounds(28f, 28f, 172f, 172f),
                    64f to 64f, 136f to 64f, 136f to 136f, 64f to 136f)
            }
            Identity.NEUTRAL -> {
                val outline = path { rect(45f, 45f, 155f, 155f) }
                Frame(FrameShape.SQUARE, identity, outline, outline, Bounds(45f, 45f, 155f, 155f),
                    45f to 45f, 155f to 45f, 155f to 155f, 45f to 155f)
            }
            Identity.UNKNOWN -> {
                val outline = path {
                    move(63f, 63f)
                    cubic(63f, 20f, 137f, 20f, 137f, 63f)
                    cubic(180f, 63f, 180f, 137f, 137f, 137f)
                    cubic(137f, 180f, 63f, 180f, 63f, 137f)
                    cubic(20f, 137f, 20f, 63f, 63f, 63f)
                    close()
                }
                Frame(FrameShape.QUATREFOIL, identity, outline, outline, Bounds(30f, 30f, 170f, 170f),
                    63f to 63f, 137f to 63f, 137f to 137f, 63f to 137f)
            }
        }

        private fun openBottom(identity: Identity): Frame {
            val outline = when (identity) {
                Identity.FRIEND -> path {
                    move(155f, 150f)
                    cubic(155f, 50f, 115f, 30f, 100f, 30f)
                    cubic(85f, 30f, 45f, 50f, 45f, 150f)
                }
                Identity.HOSTILE -> path { polyline(45f, 150f, 45f, 70f, 100f, 20f, 155f, 70f, 155f, 150f) }
                Identity.NEUTRAL -> path { polyline(45f, 150f, 45f, 30f, 155f, 30f, 155f, 150f) }
                Identity.UNKNOWN -> path {
                    move(65f, 150f)
                    cubic(10f, 150f, 15f, 60f, 65f, 60f)
                    cubic(65f, 10f, 135f, 10f, 135f, 60f)
                    cubic(185f, 60f, 190f, 150f, 135f, 150f)
                }
            }
            val top = if (identity == Identity.HOSTILE) 20f else 30f
            val left = if (identity == Identity.UNKNOWN) 25f else 45f
            val box = Bounds(left, top, 200f - left, 150f)
            return Frame(FrameShape.OPEN_BOTTOM, identity, outline, outline + PathOp.Close, box,
                60f to 70f, 140f to 70f, 155f to 150f, 45f to 150f)
        }

        private fun openTop(identity: Identity): Frame {
            val outline = when (identity) {
                Identity.FRIEND -> path {
                    move(45f, 50f)
                    cubic(45f, 150f, 85f, 170f, 100f, 170f)
                    cubic(115f, 170f, 155f, 150f, 155f, 50f)
                }
                Identity.HOSTILE -> path { polyline(45f, 50f, 45f, 130f, 100f, 180f, 155f, 130f, 155f, 50f) }
                Identity.NEUTRAL -> path { polyline(45f, 50f, 45f, 170f, 155f, 170f, 155f, 50f) }
                Identity.UNKNOWN -> path {
                    move(65f, 50f)
                    cubic(10f, 50f, 15f, 140f, 65f, 140f)
                    cubic(65f, 190f, 135f, 190f, 135f, 140f)
                    cubic(185f, 140f, 190f, 50f, 135f, 50f)
                }
            }
            val bottom = if (identity == Identity.HOSTILE) 180f else 170f
            val left = if (identity == Identity.UNKNOWN) 25f else 45f
            val box = Bounds(left, 50f, 200f - left, bottom)
            return Frame(FrameShape.OPEN_TOP, identity, outline, outline + PathOp.Close, box,
                45f to 50f, 155f to 50f, 140f to 130f, 60f to 130f)
        }

        /** The filled cap that marks a space track, drawn inside the top of the air frame. */
        fun spaceCap(identity: Identity): List<PathOp> = when (identity) {
            Identity.FRIEND -> path {
                move(68f, 50f)
                cubic(80f, 35f, 90f, 30f, 100f, 30f)
                cubic(110f, 30f, 120f, 35f, 132f, 50f)
                close()
            }
            Identity.HOSTILE -> path { polyline(67f, 50f, 100f, 20f, 133f, 50f).close() }
            Identity.NEUTRAL -> path { rect(45f, 30f, 155f, 50f) }
            Identity.UNKNOWN -> path {
                move(73f, 45f)
                cubic(80f, 18f, 120f, 18f, 127f, 45f)
                close()
            }
        }
    }
}
