package dev.mseok.harugarden.flora

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * All 48 plants of the garden, drawn with code.
 *
 * How it works: a plant is a row in one of the four tables at the end of this file (name, line, three colour
 * versions, drawing). The drawing calls a few shared routines of [Pen]:
 *   stand / stalks / twig  put stalks, leaves and heads in place,
 *   leaf                   draws every leaf from a half outline,
 *   flower                 draws every flower made of petals, as rings of petals that turn in space,
 *   bud / sheath           let any other head come out of a green bud.
 * Because petals really turn from "closed around the axis" to "open", a bud of any flower looks the same and
 * opening needs no special code. Plants without such petals (mushroom, fern, cactus ...) have their own routine.
 *
 * Lengths in the tables are fractions of the plant's height. Angles are degrees, 0 = up, positive = clockwise.
 */

/** A plant as the album lists it. [set] is an index into [Flora.setNames], [line] one short true sentence. */
data class Species(val id: Int, val name: String, val set: Int, val line: String)

object Flora {
    val setNames: List<String> = listOf("들꽃", "숲속", "앞뜰", "연못과 온실")
    val species: List<Species> = plants.mapIndexed { i, p -> Species(i, p.name, i / PER_SET, p.line) }
}

private const val PER_SET = 12

/**
 * Draws plant [id] standing on [base]. [height] is the full grown height in px.
 * [growth] 0..1: 0 = tiny sprout, 1 = full plant. [bloom] 0..1: 0 = closed bud, 1 = fully open.
 * [sway] about -1..1 bends the plant sideways. [variant] 0..2 picks the colour version. [rich] adds extra blossoms.
 */
fun DrawScope.drawPlant(
    id: Int, variant: Int, seed: Int, base: Offset, height: Float, growth: Float, bloom: Float,
    sway: Float = 0f, rich: Boolean = false,
) {
    val plant = plants[id]
    val hue = plant.hues[variant.mod(plant.hues.size)]
    val pen = Pen(this, base, height, hue, seed, growth.coerceIn(0f, 1f), bloom.coerceIn(0f, 1f), sway, rich, flat = null)
    plant.draw(pen)
}

/** The colour a plant is remembered by, and the fine line around it for the ones that are nearly white. */
data class FlowerTone(val main: Color, val edge: Color)

fun flowerTone(id: Int, variant: Int): FlowerTone = plants[id].hues.let { it[variant.mod(it.size)].main }.let { FlowerTone(it.base, it.edge) }

/** The full grown, open plant in one flat [color]: the album slot of a plant that was not found yet. */
fun DrawScope.drawPlantSilhouette(id: Int, base: Offset, height: Float, color: Color) {
    val plant = plants[id]
    val pen = Pen(this, base, height, plant.hues[0], seed = 0, growth = 1f, bloom = 1f, sway = 0f, rich = false, flat = color.copy(alpha = 1f))
    if (color.alpha == 1f) return plant.draw(pen)
    // Shapes overlap, so a see-through colour has to be applied once to the whole picture.
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(base.x - height, base.y - 1.3f * height, base.x + height, base.y + .3f * height), Paint().apply { alpha = color.alpha })
        plant.draw(pen)
        canvas.restore()
    }
}

// ---------------------------------------------------------------- numbers

private fun sinD(degrees: Float) = sin(degrees * (PI / 180).toFloat())
private fun cosD(degrees: Float) = cos(degrees * (PI / 180).toFloat())
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Smooth step from 0 at [from] to 1 at [to]. */
private fun ease(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

private fun mix(a: Color, b: Color, t: Float) =
    Color(lerp(a.red, b.red, t), lerp(a.green, b.green, t), lerp(a.blue, b.blue, t))

// ---------------------------------------------------------------- colours

/** One paint: [base] for the lit side, [deep] for the back and folds, [edge] for the fine outline. */
private class Tone(base: Long, deep: Long, edge: Long) {
    val base = Color(base)
    val deep = Color(deep)
    val edge = Color(edge)
}

private val WHITE = Tone(0xFFFFFDF8, 0xFFD5DCE8, 0xFF8793AA)
private val CREAM = Tone(0xFFFFF1CC, 0xFFEBD08F, 0xFFB9975A)
private val LEMON = Tone(0xFFFFEE8C, 0xFFF1C945, 0xFFC09324)
private val YELLOW = Tone(0xFFFFD440, 0xFFF0A21C, 0xFFB8740F)
private val AMBER = Tone(0xFFFFB52E, 0xFFE2811A, 0xFFA8590F)
private val APRICOT = Tone(0xFFFFC592, 0xFFF2935C, 0xFFBE633A)
private val ORANGE = Tone(0xFFFF9447, 0xFFE0621F, 0xFFA8421A)
private val CORAL = Tone(0xFFFF8573, 0xFFE05547, 0xFFA8362F)
private val RED = Tone(0xFFF04F47, 0xFFBE2D35, 0xFF861C2A)
private val WINE = Tone(0xFFC4304F, 0xFF861C3A, 0xFF5E1129)
private val ROSE = Tone(0xFFF4709A, 0xFFCB3F70, 0xFF942950)
private val PINK = Tone(0xFFFBAAC4, 0xFFE6779E, 0xFFB44D74)
private val BLUSH = Tone(0xFFFFDDE3, 0xFFF3AABC, 0xFFC07388)
private val MAGENTA = Tone(0xFFE0529F, 0xFFA82C7A, 0xFF781B56)
private val LILAC = Tone(0xFFD3B4F0, 0xFFA881D2, 0xFF7755A3)
private val PURPLE = Tone(0xFFA36CD8, 0xFF7445AE, 0xFF502C80)
private val VIOLET = Tone(0xFF7A66D6, 0xFF503FA4, 0xFF352877)
private val BLUE = Tone(0xFF6C95F0, 0xFF4367C6, 0xFF2C4692)
private val SKY = Tone(0xFFA8D0F8, 0xFF6FA5E2, 0xFF4676B0)
private val SILVER = Tone(0xFFF8F2E8, 0xFFB9A892, 0xFF877868)
private val TAN = Tone(0xFFE3BE86, 0xFFBC8D55, 0xFF85602F)
private val CHESTNUT = Tone(0xFFB9552F, 0xFF87381F, 0xFF5C2415)
private val BROWN = Tone(0xFF9C6440, 0xFF6E422A, 0xFF4B2B1B)
private val COCOA = Tone(0xFF6E4637, 0xFF4A2D25, 0xFF331D18)

private val GREEN = Tone(0xFF6DBB5E, 0xFF45944C, 0xFF2F6E3C)
private val FRESH = Tone(0xFF97CF62, 0xFF66A948, 0xFF447F37)
private val LIME = Tone(0xFFD3DE84, 0xFF9DB04E, 0xFF66793A)
private val DEEP = Tone(0xFF4DA468, 0xFF2F7D53, 0xFF1F5A3F)
private val SAGE = Tone(0xFFA3C7A6, 0xFF75A182, 0xFF4F7A61)
private val TEAL = Tone(0xFF6DB79A, 0xFF418E76, 0xFF2B6856)
private val OLIVE = Tone(0xFFB1BE62, 0xFF879A44, 0xFF5E6F30)
private val COPPER = Tone(0xFFD99A5B, 0xFFAF6B3B, 0xFF7E4826)
private val BARK = Tone(0xFFA67A5C, 0xFF7C5441, 0xFF5A3A2D)
private val BLACKBERRY = Tone(0xFF80508A, 0xFF55305F, 0xFF33193C)
private val INK = Tone(0xFF54354B, 0xFF38212F, 0xFF24131E)

/** Colours of one version of a plant. [accent] is the second flower colour, [core] the middle of the flower. */
private class Hue(val main: Tone, val accent: Tone = WHITE, val core: Tone = YELLOW)

private fun hues(vararg tones: Tone, accent: Tone = WHITE, core: Tone = YELLOW) = tones.map { Hue(it, accent, core) }

// ---------------------------------------------------------------- outlines

/**
 * Half the outline of a petal or leaf, from its foot (0,0) to its tip (1,0). Six numbers per curve, in pairs
 * "along, across". The other half is the mirror image.
 */
private class Shape(vararg val c: Float)

private val ROUND = Shape(.12f, .3f, .3f, 1f, .64f, 1f, .88f, 1f, 1f, .5f, 1f, 0f)
private val OVAL = Shape(.08f, .55f, .28f, 1f, .52f, 1f, .78f, 1f, 1f, .5f, 1f, 0f)
private val POINT = Shape(.1f, .5f, .25f, 1f, .45f, 1f, .7f, 1f, .86f, .32f, 1f, 0f)
private val STRAP = Shape(.1f, .5f, .3f, .85f, .55f, 1f, .85f, 1.1f, 1f, .75f, 1f, 0f)
private val NOTCH = Shape(.12f, .3f, .3f, 1f, .68f, 1f, .92f, 1f, 1.04f, .62f, .99f, .34f, .97f, .18f, .93f, .06f, .9f, 0f)
private val TOOTH = Shape(.2f, .28f, .4f, 1f, .78f, 1f, .92f, 1f, .97f, .85f, .97f, .68f, .97f, .55f, .92f, .5f, .92f, .42f, .92f, .3f, 1f, .25f, 1f, 0f)
private val RUFFLE = Shape(.1f, .4f, .25f, 1f, .56f, 1.02f, .7f, 1.04f, .7f, .82f, .84f, .82f, .97f, .82f, .92f, .42f, .97f, .36f, 1.02f, .28f, .96f, .1f, .97f, 0f)
private val STAR = Shape(0f, .5f, .3f, 1.05f, .46f, .98f, .62f, .84f, .78f, .28f, 1f, 0f)
private val CUPPED = Shape(.04f, .6f, .2f, 1.02f, .5f, 1f, .78f, .98f, .84f, .4f, 1f, 0f)
private val WEDGE = Shape(.3f, .37f, .6f, .74f, .8f, 1f, .93f, .74f, 1f, .36f, 1f, 0f)
private val FRINGE = Shape(
    .2f, .12f, .4f, .8f, .72f, 1f, .8f, .9f, .92f, .95f, .93f, .84f, .86f, .75f, .86f, .7f, .86f, .66f,
    .95f, .62f, 1f, .58f, .99f, .48f, .9f, .42f, .89f, .36f, .89f, .32f, .98f, .26f, 1.03f, .16f, 1.02f, 0f,
)
private val BLADE = Shape(.08f, .8f, .25f, 1f, .45f, .95f, .75f, .8f, .92f, .25f, 1f, 0f)
private val BROAD = Shape(.02f, .6f, .14f, 1f, .38f, 1f, .68f, 1f, .86f, .36f, 1f, 0f)
private val HEART = Shape(-.12f, .12f, -.22f, .95f, .14f, 1f, .48f, 1.04f, .72f, .42f, 1f, 0f)
private val PAD = Shape(.02f, .35f, .2f, 1f, .6f, 1f, .9f, 1f, 1f, .55f, 1f, 0f)
private val CLAW = Shape(.05f, .4f, .12f, .62f, .3f, .72f, .36f, .7f, .4f, .62f, .44f, .66f, .6f, .9f, .75f, 1f, .92f, .98f, .92f, .6f, .96f, .3f, .96f, 0f)
private val FAT = Shape(0f, .7f, .2f, 1f, .5f, 1f, .8f, 1f, 1f, .7f, 1f, 0f)

/** Outline with [n] saw teeth on each side. [depth] is how far the cuts go in, [back] pulls the teeth towards the foot. */
private fun toothed(n: Int, depth: Float, back: Float = 0f, belly: Float = .5f): Shape {
    val c = ArrayList<Float>()
    fun straight(s: Float, w: Float) { repeat(3) { c += s; c += w } }
    fun wide(s: Float) = if (s < belly) sinD(90f * s / belly) else cosD(90f * (s - belly) / (1 - belly))
    for (i in 1..n) {
        val s = i / (n + 1f)
        straight(s - back, wide(s))
        straight(s + .3f / (n + 1), wide(s) * (1 - depth))
    }
    straight(1f, 0f)
    return Shape(*c.toFloatArray())
}

// ---------------------------------------------------------------- leaves

/**
 * [width] is half the width as a share of the length. [petiole] is the bare part of the length.
 * [leaflets] > 1 makes a feathered leaf. [threads] draws the leaflets as fine lines, as on cosmos.
 * [mottled] leaves have dark patches.
 */
private class Leaf(
    val shape: Shape, val width: Float, val green: Tone = GREEN, val petiole: Float = 0f,
    val leaflets: Int = 1, val threads: Boolean = false, val mottled: Boolean = false,
)

/** How far the patches of a mottled leaf lie from its middle line. */
private val MOTTLES = floatArrayOf(.35f, -.5f, .62f, -.18f, .28f, -.62f, .55f, -.25f, .2f)

private val COTYLEDON = Leaf(OVAL, .34f, FRESH)

// ---------------------------------------------------------------- flowers

private enum class Ink { MAIN, DEEP, ACCENT }

/**
 * A ring of [count] equal petals. [length] and half [width] are shares of the flower's size. When open, a petal
 * leaves the axis at angle [from] and has turned to angle [to] at its tip: 0 = along the axis, 90 = flat open,
 * more = bent backwards. [step] turns the ring by a share of the gap between petals. [at] sets the petals'
 * places around the axis one by one, for flowers with a face (90 = away from us, 270 = towards us).
 * [throat] is how far the second colour reaches out from the foot. [veins] draws three fine lines there.
 * [glow] puts a soft light along the middle of the petal.
 */
private class Ring(
    val count: Int, val length: Float, val width: Float, val from: Float, val to: Float, val shape: Shape,
    val step: Float = 0f, val at: FloatArray? = null, val ink: Ink = Ink.MAIN,
    val throat: Float = 0f, val throatInk: Ink = Ink.DEEP, val edged: Boolean = true,
    val veins: Boolean = false, val glow: Boolean = false,
)

/** [tilt] 0 = seen from the side, 90 = facing us. [foot] is the distance of the petals from the axis. */
private class Flower(
    vararg val rings: Ring, val tilt: Float = 60f, val foot: Float = 0f,
    /** Many thin petals: each ring is painted in one go. */
    val fine: Boolean = false,
    /** False for flowers whose green cover is gone once they are open. */
    val calyx: Boolean = true,
    /** Silky hairs on the outside of the petals. */
    val downy: Boolean = false,
    /** Colour of the leaves around the bud. */
    val cover: Tone = GREEN,
    val core: Pen.(Head, Float) -> Unit = { _, _ -> },
)

/** A flower's place in space. [ex],[ey] and [ux],[uy] are its sideways and upward directions on the screen. */
private class Head(val x: Float, val y: Float, private val turn: Float, private val tilt: Float, val open: Float = 1f) {
    val ex = cosD(turn)
    val ey = sinD(turn)
    val ux = sinD(turn)
    val uy = -cosD(turn)
    val face = sinD(tilt)
    val side = cosD(tilt)

    /** The point [e] px sideways and [u] px upwards from the flower's foot, on the screen. */
    fun toX(e: Float, u: Float) = x + e * ex + u * ux
    fun toY(e: Float, u: Float) = y + e * ey + u * uy
    fun moved(e: Float, u: Float) = Head(toX(e, u), toY(e, u), turn, tilt, open)
}

/** Where a stalk ends, with its heading there and the size of the flower on it (if [Pen.stand] draws one). */
private class Spot(val x: Float, val y: Float, val turn: Float, val size: Float = 0f)

/** A stalk in px, as a cubic curve. */
private class Stalk(
    val x0: Float, val y0: Float, val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x3: Float, val y3: Float,
) {
    fun x(t: Float) = at(x0, x1, x2, x3, t)
    fun y(t: Float) = at(y0, y1, y2, y3, t)

    /** Heading in degrees, 0 = up. */
    fun turn(t: Float) = atan2(slope(x0, x1, x2, x3, t), -slope(y0, y1, y2, y3, t)) * (180 / PI).toFloat()
    val length get() = hypot(x3 - x0, y3 - y0)

    private fun at(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val u = 1 - t
        return u * u * u * a + 3 * u * u * t * b + 3 * u * t * t * c + t * t * t * d
    }

    private fun slope(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val u = 1 - t
        return u * u * (b - a) + 2 * u * t * (c - b) + t * t * (d - c)
    }
}

// ---------------------------------------------------------------- the pen

/** Everything one plant is drawn with: its colours, its state, and the drawing routines. Made anew for every call. */
private class Pen(
    private val scope: DrawScope, val base: Offset, val h: Float, val hue: Hue, private val seed: Int,
    val growth: Float, val bloom: Float, val sway: Float, val rich: Boolean, private val flat: Color?,
) {
    private val path = Path()
    val thin = Stroke(h * .006f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val hair = Stroke(h * .004f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val main get() = hue.main

    /** The middle of the flower: golden on rich days. */
    val core get() = if (rich) AMBER else hue.core

    /** Size of buds and flowers while the plant is still growing, 0..1. */
    val swell = ease(.12f, .85f, growth)

    // ---- chance: the same seed and key always give the same number

    /** 0..1 */
    fun chance(key: Int): Float {
        var x = seed * 374761393 + key * 668265263
        x = (x xor (x ushr 13)) * 1274126177
        x = x xor (x ushr 16)
        return (x and 0xFFFF) / 65535f
    }

    fun jitter(key: Int, amount: Float) = (chance(key) * 2 - 1) * amount

    /** Progress of part [i] of [n] when the parts follow one another. All parts are done when [whole] is 1. */
    fun stage(i: Int, n: Int, whole: Float) = if (n < 2) whole else (whole * 1.3f - .3f * i / (n - 1)).coerceIn(0f, 1f)
    fun opening(i: Int, n: Int) = stage(i, n, bloom)

    // ---- places: plant units to px, with the wind

    fun px(x: Float, y: Float) = base.x + h * (x + sway * .09f * y * abs(y))
    fun py(y: Float) = base.y - h * y

    // ---- painting

    private fun fill(color: Color) = scope.drawPath(path, flat ?: color)
    private fun line(color: Color, width: Float) =
        scope.drawPath(path, flat ?: color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

    /** Fills and outlines the current path, then starts a new one. */
    fun paint(color: Color, edge: Color? = null, outline: Stroke = thin) {
        fill(color)
        if (edge != null) scope.drawPath(path, flat ?: edge, style = outline)
        path.rewind()
    }

    fun stroke(color: Color, width: Float) {
        line(color, width)
        path.rewind()
    }

    /** A thick line with round ends and an outline. */
    fun outlinedStroke(tone: Tone, width: Float, rim: Float = h * .006f) {
        line(tone.edge, width + 2 * rim)
        stroke(tone.base, width)
    }

    fun dot(x: Float, y: Float, radius: Float, color: Color) = scope.drawCircle(flat ?: color, radius, Offset(x, y))
    fun moveTo(x: Float, y: Float) = path.moveTo(x, y)
    fun lineTo(x: Float, y: Float) = path.lineTo(x, y)
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) = path.quadraticTo(x1, y1, x2, y2)
    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = path.cubicTo(x1, y1, x2, y2, x3, y3)
    fun close() = path.close()
    fun ellipse(x: Float, y: Float, rx: Float, ry: Float) = path.addOval(Rect(x - rx, y - ry, x + rx, y + ry))
    fun circle(x: Float, y: Float, r: Float) = path.addOval(Rect(x - r, y - r, x + r, y + r))

    // ---- frame: maps "along s, across w" to px. The middle line may bend, the width turns with it.

    private var ox = 0f; private var oy = 0f
    private var ax = 0f; private var ay = 0f
    private var bx = 0f; private var by = 0f
    private var wx = 0f; private var wy = 0f
    private var vx = 0f; private var vy = 0f

    fun fx(s: Float, w: Float) = ox + s * ax + s * s * bx + w * (wx + s * vx)
    fun fy(s: Float, w: Float) = oy + s * ay + s * s * by + w * (wy + s * vy)

    /** A flat frame at (x,y) heading to [turn] and bending by [curl] towards its end. */
    fun frame(x: Float, y: Float, turn: Float, length: Float, width: Float, curl: Float = 0f) {
        val sin0 = sinD(turn); val cos0 = cosD(turn)
        val sin1 = sinD(turn + curl); val cos1 = cosD(turn + curl)
        ox = x; oy = y
        ax = length * sin0; ay = -length * cos0
        bx = length * (sin1 - sin0) / 2; by = -length * (cos1 - cos0) / 2
        wx = width * cos0; wy = width * sin0
        vx = width * (cos1 - cos0); vy = width * (sin1 - sin0)
    }

    /** The frame of a petal of [head]. Returns how much of its inner side faces us, -1..1. */
    fun petalFrame(head: Head, azimuth: Float, from: Float, to: Float, length: Float, width: Float, foot: Float): Float {
        val ca = cosD(azimuth); val sa = sinD(azimuth)
        val sin0 = sinD(from); val cos0 = cosD(from)
        val sin1 = sinD(to); val cos1 = cosD(to)
        val e0 = ca * sin0; val u0 = head.side * cos0 + head.face * sa * sin0
        val e1 = ca * sin1; val u1 = head.side * cos1 + head.face * sa * sin1
        fun x(e: Float, u: Float) = e * head.ex + u * head.ux
        fun y(e: Float, u: Float) = e * head.ey + u * head.uy
        val fu = head.face * sa
        ox = head.x + foot * x(ca, fu); oy = head.y + foot * y(ca, fu)
        ax = length * x(e0, u0); ay = length * y(e0, u0)
        bx = length * x(e1 - e0, u1 - u0) / 2; by = length * y(e1 - e0, u1 - u0) / 2
        val tu = head.face * ca
        wx = width * x(-sa, tu); wy = width * y(-sa, tu)
        vx = 0f; vy = 0f
        val middle = (from + to) / 2
        return head.face * sinD(middle) + head.side * sa * cosD(middle)
    }

    fun goTo(s: Float, w: Float) = path.moveTo(fx(s, w), fy(s, w))
    fun drawTo(s: Float, w: Float) = path.lineTo(fx(s, w), fy(s, w))
    fun curveTo(s1: Float, w1: Float, s2: Float, w2: Float, s3: Float, w3: Float) =
        path.cubicTo(fx(s1, w1), fy(s1, w1), fx(s2, w2), fy(s2, w2), fx(s3, w3), fy(s3, w3))

    /** Adds [shape] in the current frame to the path, shrunk to [reach] and [spread]. [half] = only that side (1 or -1). */
    fun trace(shape: Shape, reach: Float = 1f, spread: Float = 1f, half: Int = 0) {
        val c = shape.c
        val sign = if (half < 0) -spread else spread
        goTo(0f, 0f)
        for (i in c.indices step 6) {
            curveTo(c[i] * reach, c[i + 1] * sign, c[i + 2] * reach, c[i + 3] * sign, c[i + 4] * reach, c[i + 5] * sign)
        }
        if (half == 0) {
            for (i in c.size - 6 downTo 0 step 6) {
                val s = if (i == 0) 0f else c[i - 2]
                val w = if (i == 0) 0f else c[i - 1]
                curveTo(c[i + 2] * reach, -c[i + 3] * sign, c[i] * reach, -c[i + 1] * sign, s * reach, -w * sign)
            }
        } else {
            path.quadraticTo(ox + ax * reach / 2, oy + ay * reach / 2, ox, oy)
        }
        path.close()
    }

    /** Adds the middle line of the current frame. */
    fun midline(from: Float, to: Float) {
        goTo(from, 0f)
        val control = (from + to) / 2
        path.quadraticTo(ox + control * ax + from * to * bx, oy + control * ay + from * to * by, fx(to, 0f), fy(to, 0f))
    }

    // ---- stalks

    /** A stalk from (x0,y0) to (x1,y1) in px that leaves with heading [out] and arrives with heading [into]. A larger [arc] bows it more. */
    fun stalk(x0: Float, y0: Float, x1: Float, y1: Float, out: Float, into: Float, arc: Float = .38f): Stalk {
        val reach = hypot(x1 - x0, y1 - y0) * arc
        return Stalk(
            x0, y0, x0 + reach * sinD(out), y0 - reach * cosD(out),
            x1 - reach * sinD(into), y1 + reach * cosD(into), x1, y1,
        )
    }

    /** Height of the main stem: a sprout of [growth] 0 is an eighth of the plant. */
    val rise get() = lerp(.12f, 1f, growth * lerp(.7f, 1f, growth))

    /** How far a stem of this height leans out: young ones stand upright, they spread and bow later. */
    private fun lean(rise: Float) = rise * lerp(.4f, 1f, rise)

    /** Stem number [i] of [n] from the soil to (x,y), at its current growth. */
    fun stem(i: Int, n: Int, x: Float, y: Float, into: Float, foot: Float = 0f, out: Float = -into * .15f, arc: Float = .38f): Stalk {
        val g = stage(i, n, growth)
        val rise = if (i == 0) rise else g * lerp(.4f, 1f, g)
        val tall = y * rise * (1 - .05f * chance(i + 70))
        val lean = lean(rise)
        val wide = (x + jitter(i + 80, .015f)) * lean
        return stalk(px(foot * rise, 0f), py(0f), px(foot * rise + wide, tall), py(tall), out * rise, into * lean + sway * 12 * tall, arc)
    }

    /** A side stalk of [parent] starting at [t], ending at plant position (x,y). */
    fun branch(parent: Stalk, t: Float, i: Int, n: Int, x: Float, y: Float, into: Float): Stalk {
        val g = stage(i, n, growth)
        val fromX = parent.x(t); val fromY = parent.y(t)
        val tall = y * rise
        val reach = g * lerp(.5f, 1f, g)
        val toX = lerp(fromX, px((x + jitter(i + 80, .015f)) * lean(rise), tall), reach)
        val toY = lerp(fromY, py(tall), reach)
        val side = if (x < 0) -1 else 1
        return stalk(fromX, fromY, toX, toY, parent.turn(t) + side * 22, into + sway * 12 * tall)
    }

    /** Draws a stalk that gets thinner from [w0] to [w1] (shares of the height). */
    fun draw(s: Stalk, w0: Float = .02f, w1: Float = .012f, tone: Tone = GREEN) {
        val thick = h * lerp(.55f, 1f, growth)
        ribbon(s, 0f, 1f) { t -> thick * lerp(w0, w1, t) / 2 }
        paint(tone.deep, tone.edge)
        ribbon(s, 0f, 1f, right = .1f) { t -> thick * lerp(w0, w1, t) / 2 }
        paint(tone.base)
    }

    /**
     * Adds a band along part of a stalk to the path. [half] gives half the width in px for
     * the share 0..1 of the band, [right] trims the right side.
     */
    inline fun ribbon(s: Stalk, from: Float, to: Float, right: Float = 1f, half: (Float) -> Float) {
        val n = 18
        for (i in 0..2 * n + 1) {
            val left = i <= n
            val k = (if (left) i else 2 * n + 1 - i) / n.toFloat()
            val t = lerp(from, to, k)
            val turn = s.turn(t.coerceIn(.01f, .99f))
            val w = half(k) * if (left) -1f else right
            val x = s.x(t) + w * cosD(turn)
            val y = s.y(t) + w * sinD(turn)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    /** The two seed leaves every plant starts with. They wither when the real leaves are there. */
    fun sprout(s: Stalk) {
        val size = h * .085f * (1 - ease(.18f, .5f, growth))
        if (size < 1f) return
        val t = (h * lerp(.1f, .05f, ease(.05f, .4f, growth)) / s.length).coerceAtMost(1f)
        for (side in intArrayOf(-1, 1)) leaf(COTYLEDON, s.x(t), s.y(t), s.turn(t) + side * 58, size)
    }

    // ---- leaves

    /** [span] is the length in px from foot to tip. */
    fun leaf(l: Leaf, x: Float, y: Float, turn: Float, span: Float, curl: Float = 0f) {
        if (span < 1f) return
        // The last leaflet reaches beyond the end of the middle rib.
        val length = if (l.leaflets > 1 && !l.threads) span * .74f else span
        val shadeSide = if (turn + curl / 2 >= 0) 1 else -1
        var x0 = x; var y0 = y; var turn0 = turn; var curl0 = curl; var size = length
        if (l.petiole > 0f || l.leaflets > 1) {
            frame(x, y, turn, length, 1f, curl)
            midline(0f, if (l.leaflets > 1) .96f else l.petiole + .05f)
            stroke(l.green.deep, min(h * .009f, length * .04f))
            if (l.leaflets == 1) {
                x0 = fx(l.petiole, 0f); y0 = fy(l.petiole, 0f)
                turn0 = turn + curl * l.petiole; curl0 = curl * (1 - l.petiole); size = length * (1 - l.petiole)
            }
        }
        if (l.threads) return threads(l, x, y, turn, length, curl)
        if (l.leaflets == 1) {
            frame(x0, y0, turn0, size, size * l.width, curl0)
            trace(l.shape)
            paint(l.green.base, l.green.edge)
            trace(l.shape, half = shadeSide)
            paint(l.green.deep)
            if (l.mottled) {
                for (i in 0..8) circle(fx(.17f + .078f * i, MOTTLES[i]), fy(.17f + .078f * i, MOTTLES[i]), size * (.028f - .001f * i))
                paint(mix(l.green.deep, WINE.deep, .42f))
            }
            midline(.02f, .86f)
            stroke(l.green.edge, h * .004f)
            return
        }
        for (pass in 0..1) {
            eachLeaflet(l, x, y, turn, length, curl) { lx, ly, lturn, llength ->
                frame(lx, ly, lturn, llength, llength * l.width)
                trace(l.shape, half = if (pass == 0) 0 else shadeSide)
            }
            if (pass == 0) paint(l.green.base, l.green.edge) else paint(l.green.deep)
        }
    }

    private inline fun eachLeaflet(l: Leaf, x: Float, y: Float, turn: Float, length: Float, curl: Float, place: (Float, Float, Float, Float) -> Unit) {
        val pairs = l.leaflets / 2
        for (i in 0..pairs) {
            val s = lerp(if (l.petiole > 0f) l.petiole else .2f, 1f, i / (pairs + .35f)).coerceAtMost(.95f)
            frame(x, y, turn, length, 1f, curl)
            val lx = fx(s, 0f); val ly = fy(s, 0f)
            val heading = turn + curl * s
            val size = length * 1.25f * (1 - l.petiole) / sqrt(pairs + 1.4f) * lerp(.8f, .62f, i / pairs.toFloat())
            if (i == pairs) place(lx, ly, heading, size)
            else {
                place(lx, ly, heading - 58, size)
                place(lx, ly, heading + 58, size)
            }
        }
    }

    private fun threads(l: Leaf, x: Float, y: Float, turn: Float, length: Float, curl: Float) {
        val pairs = l.leaflets / 2
        frame(x, y, turn, length, length, curl)
        for (i in 0 until pairs) {
            val s = lerp(.24f, .84f, i / (pairs - 1f))
            val reach = .42f * (1 - .6f * s)
            // Every thread points forward and forks once on each side.
            for (side in intArrayOf(-1, 1)) {
                goTo(s, 0f); drawTo(s + reach * .9f, side * reach * .72f)
                goTo(s + reach * .36f, side * reach * .29f); drawTo(s + reach * .98f, side * reach * .26f)
                goTo(s + reach * .3f, side * reach * .24f); drawTo(s + reach * .52f, side * reach * .76f)
            }
        }
        stroke(l.green.deep, min(h * .0085f, length * .03f))
    }

    /** How long a leaf may be before it leaves the plant's box, which is .8 of the height wide. */
    private fun roomFor(x: Float, turn: Float): Float {
        val across = sinD(turn)
        val room = .39f * h - (x - base.x) * if (across < 0) -1 else 1
        return room.coerceAtLeast(0f) / abs(across).coerceAtLeast(.1f)
    }

    /** [n] leaves along stalk [s] between [from] and [to]. They unfold one after the other as the plant grows. */
    fun leavesOn(
        s: Stalk, l: Leaf, n: Int, from: Float, to: Float, size: Float,
        angle: Float = 55f, curl: Float = 25f, pairs: Boolean = false, taper: Float = .35f,
    ) {
        for (i in 0 until n) {
            val k = if (n == 1) 0f else i / (n - 1f)
            val t = lerp(from, to, k)
            val young = ease(.1f + .38f * t, .5f + .5f * t, growth)
            val length = h * size * young * (1 - taper * k) * (1 + jitter(i + 20, .07f))
            val first = if (i % 2 == 0) 1 else -1
            for (side in if (pairs) intArrayOf(first, -first) else intArrayOf(first)) {
                val turn = s.turn(t) + side * (angle + jitter(i + 30 + 5 * side, 7f)) * lerp(.4f, 1f, young)
                leaf(l, s.x(t), s.y(t), turn, min(length, roomFor(s.x(t), turn + side * curl / 2)), side * curl)
            }
        }
    }

    /** [n] leaves fanned out from the soil, [spread] degrees to each side. */
    fun leavesAtFoot(l: Leaf, n: Int, size: Float, spread: Float, curl: Float = 30f, width: Float = .02f) {
        for (i in 0 until n) {
            // Outer leaves first, so that the upright ones in the middle cover them.
            val k = 1 - (i / 2) / ((n + 1) / 2f)
            val side = if (i % 2 == 0) 1 else -1
            val lonely = n % 2 == 1 && i == n - 1
            val young = ease(.08f + .3f * (1 - k), .6f + .4f * (1 - k), growth)
            val bend = side * curl * k
            // Wide leaves lie less flat, so that no leaf dips into the soil.
            val flattest = 84 - 60 * l.width * (1 - l.petiole) - abs(bend) / 2
            val turn = (lerp(.4f, 1f, young) * side * (if (lonely) spread * .12f else spread * k) + jitter(i + 50, 5f)).coerceIn(-flattest, flattest)
            val foot = base.x + side * k * width * h
            leaf(l, foot, base.y, turn + sway * 4, young * min(h * size * (1 + jitter(i + 60, .08f)), roomFor(foot, turn + bend / 2)), bend)
        }
    }

    // ---- flowers

    private fun tone(ink: Ink) = if (ink == Ink.ACCENT) hue.accent else main

    /** Draws a flower at (x,y) in px. [size] is the length of its petals as a share of the height. */
    fun flower(f: Flower, x: Float, y: Float, size: Float, turn: Float, open: Float, key: Int = 0) {
        val s = h * size * swell
        if (s < .8f) return
        // A bud stands upright on its stalk. It turns its face to us while it opens.
        val head = Head(x, y, turn + jitter(key, 4f), lerp(18f, f.tilt + jitter(key + 1, 4f), ease(0f, .9f, open)), open)
        val bud = budLength(s)
        val cover = if (f.calyx) bud else bud * (1 - ease(.35f, .9f, open))
        sepals(head, cover, open, inside = true, f.cover)
        for (i in f.rings.indices) petals(f, i, head, s, bud, open, key, inside = true)
        if (open > .1f) f.core(this, head, s * ease(.1f, .85f, open))
        for (i in f.rings.indices.reversed()) petals(f, i, head, s, bud, open, key, inside = false)
        sepals(head, cover, open, inside = false, f.cover)
    }

    /** All buds have about the same size, whatever flower comes out. */
    private fun budLength(size: Float) = min(size, .085f * h * swell + .3f * size)

    private fun petals(f: Flower, index: Int, head: Head, size: Float, bud: Float, open: Float, key: Int, inside: Boolean) {
        val ring = f.rings[index]
        // Inner rings open a little later than outer ones.
        val o = ease(0f, 1f, open * 1.15f - .15f * index / f.rings.size)
        val tone = tone(ring.ink)
        val from = lerp(30f, ring.from, o)
        val to = lerp(-34f, ring.to, o)
        val gap = 360f / ring.count
        val start = 90f + ring.step * gap + if (ring.at == null) jitter(key + 7 + index, .3f) * gap else 0f
        for (k in 0 until ring.count) {
            // From the back of the flower to the front, turn by turn left and right.
            val azimuth = ring.at?.get(k) ?: (start + gap * ((k + 1) / 2) * if (k % 2 == 0) 1 else -1)
            val wild = key * 31 + index * 13 + k
            val length = lerp(bud, size * ring.length * (1 + jitter(wild, .05f)), o)
            val bend = jitter(wild + 3, 4f) * o
            val facing = petalFrame(head, azimuth, from + bend, to + bend, length, lerp(bud * min(.36f, 1.6f * ring.width), size * ring.width, o), size * f.foot * o)
            if (facing >= 0 != inside) continue
            trace(ring.shape)
            if (f.fine) continue
            val lit = .45f + .48f * ease(-.1f, .3f, facing) + .09f * cosD(azimuth - 120)
            paint(mix(tone.deep, tone.base, lit), if (ring.edged) tone.edge else null)
            if (inside && ring.throat > 0f && o > .3f) {
                trace(ring.shape, ring.throat * o, .3f + .5f * ring.throat)
                paint(if (ring.throatInk == Ink.ACCENT) hue.accent.base else mix(main.deep, main.base, .15f))
            }
            if (ring.glow) {
                trace(ring.shape, .84f, .42f)
                paint(mix(tone.base, WHITE.base, .1f + .16f * lit))
            }
            if (inside && ring.veins && o > .3f) {
                goTo(.12f, 0f); drawTo(.12f + .4f * o, 0f)
                for (side in intArrayOf(-1, 1)) { goTo(.12f, side * .06f); drawTo(.12f + .28f * o, side * .34f) }
                stroke(main.edge, h * .004f)
            }
            if (f.downy && !inside) {
                for (d in 0..8) {
                    val s = .14f + .24f * (d / 3); val w = (d % 3 - 1) * .62f
                    goTo(s, w); drawTo(s + .11f, w * 1.12f)
                }
                stroke(mix(main.base, WHITE.base, .5f), h * .004f)
            }
        }
        if (f.fine) paint(mix(tone.deep, tone.base, if (inside) 1f - .3f * (index % 2) else .5f), mix(tone.edge, tone.deep, .15f), hair)
    }

    private fun sepals(head: Head, bud: Float, open: Float, inside: Boolean, tone: Tone = GREEN) {
        if (bud < .8f) return
        val o = ease(0f, .8f, open)
        for (k in 0 until 5) {
            val azimuth = 270f + 72f * ((k + 1) / 2) * if (k % 2 == 0) 1 else -1
            val facing = petalFrame(head, azimuth, lerp(38f, 95f, o), lerp(-30f, 140f, o), bud * lerp(.78f, .7f, o), bud * lerp(.4f, .24f, o), 0f)
            if (facing >= 0 != inside) continue
            trace(POINT)
            paint(mix(tone.deep, tone.base, if (k % 2 == 0) .85f else .55f), tone.edge, if (bud < .09f * h) hair else thin)
        }
    }

    /**
     * The closed bud of a head without petals (ball, plume, crest). [content] draws that head: it comes out from
     * between the green leaves of the bud, which bend back and wither.
     */
    inline fun bud(x: Float, y: Float, size: Float, turn: Float, open: Float, content: () -> Unit) {
        budPart(x, y, size, turn, open, inside = true)
        if (open > 0f) content()
        budPart(x, y, size, turn, open, inside = false)
    }

    /**
     * The bud of a spike. Its green cover slides down the stalk to [to] and lets go of what is above it:
     * [content] gets the share of the stalk that is free.
     */
    inline fun sheath(s: Stalk, size: Float, open: Float, to: Float, content: (Float) -> Unit) {
        val at = lerp(1f, to, ease(0f, .7f, open))
        bud(s.x(at), s.y(at), size, s.turn(at.coerceAtMost(.99f)), open) { content(at) }
    }

    fun budPart(x: Float, y: Float, size: Float, turn: Float, open: Float, inside: Boolean) {
        val s = h * size * swell
        if (s < .8f || open > .75f) return
        val head = Head(x, y, turn, 20f)
        sepals(head, budLength(s) * (1 - ease(.3f, .75f, open)), open * 1.1f, inside)
        val length = budLength(s) * (1 - ease(.08f, .36f, open))
        if (inside && length > 1f) for (k in 0 until 3) {
            petalFrame(head, 90f + 120f * k, 30f + 20 * open, -34f + 40 * open, length, length * .36f, 0f)
            trace(ROUND)
            paint(mix(main.deep, main.base, .4f), main.edge)
        }
    }

    // ---- middles of flowers

    /** A round middle, lifted along the axis. Sizes in px. */
    fun disc(head: Head, radius: Float, tone: Tone, dots: Int = 0, lift: Float = 0f) {
        rim(head, lift, radius)
        paint(tone.base, tone.edge)
        for (i in 0 until dots) {
            val r = radius * .86f * sqrt((i + .5f) / dots)
            val e = r * cosD(i * 137.5f)
            val u = lift * head.side + r * sinD(i * 137.5f) * head.face
            circle(head.toX(e, u), head.toY(e, u), radius * .5f / sqrt(dots.toFloat()))
        }
        if (dots > 0) paint(tone.deep)
    }

    /** Adds a circle around the axis to the path, [lift] px above the flower's foot, with [waves] bumps. */
    fun rim(head: Head, lift: Float, radius: Float, waves: Int = 0) {
        val n = if (waves == 0) 28 else waves * 6
        for (i in 0 until n) {
            val a = 360f * i / n
            val r = if (waves == 0) radius else radius * (1 + .07f * sinD(a * waves))
            val e = r * cosD(a)
            val u = lift * head.side + r * sinD(a) * head.face
            if (i == 0) moveTo(head.toX(e, u), head.toY(e, u)) else lineTo(head.toX(e, u), head.toY(e, u))
        }
        close()
    }

    /** [n] stamens of [length] px at [angle] from the axis. They fill the arc of [span] degrees from [from]. */
    fun stamens(
        head: Head, n: Int, length: Float, angle: Float, thread: Tone, tip: Tone, bead: Float = .02f, curl: Float = 0f, from: Float = 17f, span: Float = 360f,
    ) {
        val lean = angle * lerp(.2f, 1f, head.open)
        for (i in 0 until n) {
            petalFrame(head, from + span * i / n, lean, lean + curl, length * (.85f + .3f * chance(i + 90)), 0f, 0f)
            midline(0f, 1f)
        }
        stroke(mix(thread.deep, thread.edge, .4f), h * .006f)
        for (i in 0 until n) {
            petalFrame(head, from + span * i / n, lean, lean + curl, length * (.85f + .3f * chance(i + 90)), 0f, 0f)
            circle(fx(1f, 0f), fy(1f, 0f), h * bead * .5f)
        }
        paint(tip.base, tip.edge)
    }

    /** The rolled middle of a rose or peony: ever smaller discs, each pushed to another side of the one below. */
    fun rosette(head: Head, radius: Float, waves: Int = 0) {
        val lifted = head.moved(0f, radius * .35f)
        var e = 0f; var u = 0f
        for (i in 0..4) {
            val a = 200f + 150f * i
            if (i > 0) { e += radius * .1f * cosD(a); u += radius * .08f * sinD(a) }
            rim(lifted.moved(e, u), 0f, radius * (1 - .19f * i), if (waves == 0) 0 else waves - i)
            paint(mix(main.deep, main.base, if (i % 2 == 0) .35f else .8f), main.edge)
        }
    }

    /** The trumpet of a daffodil: a cup along the axis with a wavy mouth. */
    fun cup(head: Head, foot: Float, mouth: Float, length: Float, tone: Tone, inner: Tone) {
        val top = length * head.side
        fun move(e: Float, u: Float) = moveTo(head.toX(e, u), head.toY(e, u))
        fun line(e: Float, u: Float) = lineTo(head.toX(e, u), head.toY(e, u))
        /** The front half of a circle of radius [r], from one side to the other. */
        fun front(r: Float, u: Float) {
            val low = u - abs(r) * head.face * 1.3f
            cubicTo(head.toX(-r, low), head.toY(-r, low), head.toX(r, low), head.toY(r, low), head.toX(r, u), head.toY(r, u))
        }
        move(-foot, 0f)
        line(-mouth, top)
        front(mouth, top)
        line(foot, 0f)
        front(-foot, 0f)
        close()
        paint(tone.deep, tone.edge)
        rim(head, length, mouth, waves = 8)
        paint(tone.base, tone.edge)
        rim(head, length, mouth * .62f)
        paint(inner.deep)
    }

    // ---- habits: where stalks, leaves and heads go

    /**
     * Stalks with one flower each. The first [spots] entry is the main stem, the others start from the soil or, if
     * [fork] > 0, from the main stem at that height and above. [extra] is only there on rich days.
     */
    inline fun stand(
        flower: Flower, vararg spots: Spot, extra: Spot, fork: Float = 0f, w0: Float = .022f, w1: Float = .014f, green: Tone = GREEN,
        leaves: (Stalk) -> Unit,
    ) {
        val stalks = stalks(spots, extra, fork)
        leaves(stalks[0])
        for (i in stalks.indices.reversed()) draw(stalks[i], if (i == 0) w0 else lerp(w0, w1, .6f), w1, green)
        sprout(stalks[0])
        for (i in stalks.indices.reversed()) {
            val s = stalks[i]
            val spot = if (i < spots.size) spots[i] else extra
            flower(flower, s.x3, s.y3, spot.size, s.turn(.99f), opening(i, stalks.size), key = 100 * (i + 1))
        }
    }

    /** The stalks of [stand], for plants that draw their own heads. */
    fun stalks(spots: Array<out Spot>, extra: Spot?, fork: Float): List<Stalk> {
        val all = if (rich && extra != null) spots.toList() + extra else spots.toList()
        val first = stem(0, all.size, all[0].x, all[0].y, all[0].turn)
        return all.mapIndexed { i, spot ->
            when {
                i == 0 -> first
                fork > 0f -> branch(first, fork + (i - 1) * .09f, i, all.size, spot.x, spot.y, spot.turn)
                else -> stem(i, all.size, spot.x, spot.y, spot.turn, foot = if (spot.x < 0) -.015f else .015f)
            }
        }
    }
}

// ---------------------------------------------------------------- flowers made of petals

private val DANDELION = Flower(
    Ring(20, 1f, .1f, 78f, 92f, STRAP), Ring(17, .8f, .1f, 58f, 70f, STRAP, step = .5f), Ring(12, .55f, .1f, 34f, 44f, STRAP),
    tilt = 48f, fine = true,
)
private val COSMOS = Flower(Ring(8, 1f, .345f, 76f, 90f, TOOTH, throat = .38f), tilt = 62f, foot = .1f, calyx = false) { head, s ->
    disc(head, s * .21f, core, dots = 9)
}
private val VIOLET_FACE = Flower(
    Ring(2, 1f, .27f, 80f, 104f, OVAL, at = floatArrayOf(60f, 120f)),
    Ring(2, .92f, .23f, 80f, 98f, OVAL, at = floatArrayOf(-16f, 196f), throat = .4f, throatInk = Ink.ACCENT),
    Ring(1, 1.12f, .3f, 80f, 98f, ROUND, at = floatArrayOf(270f), throat = .5f, throatInk = Ink.ACCENT, veins = true),
    tilt = 64f, calyx = false,
) { head, s -> disc(head, s * .07f, core) }
private val DIANTHUS = Flower(Ring(5, 1f, .52f, 80f, 92f, FRINGE, throat = .42f), tilt = 64f, calyx = false) { head, s ->
    disc(head, s * .1f, WHITE)
    stamens(head, 5, s * .3f, 40f, WHITE, WHITE, bead = .012f)
}
private val PASQUE = Flower(Ring(6, 1f, .34f, 48f, 16f, CUPPED), tilt = 12f, downy = true, cover = SAGE) { head, s ->
    stamens(head, 12, s * .6f, 16f, core, core, bead = .018f)
}
private val DAISY = Flower(Ring(17, 1f, .15f, 78f, 92f, STRAP), tilt = 60f, foot = .16f, calyx = false) { head, s ->
    disc(head, s * .27f, core, dots = 14)
}
private val FLEABANE = Flower(Ring(22, 1f, .075f, 76f, 88f, STRAP), tilt = 56f, foot = .3f, fine = true, calyx = false) { head, s ->
    disc(head, s * .42f, core)
}
private val AZALEA = Flower(
    Ring(1, 1.06f, .42f, 58f, 96f, CUPPED, at = floatArrayOf(90f), throat = .5f, veins = true),
    Ring(4, 1.04f, .38f, 58f, 96f, CUPPED, at = floatArrayOf(162f, 18f, 234f, 306f), throat = .36f), tilt = 56f, calyx = false,
) { head, s -> stamens(head, 6, s * .85f, 34f, main, main, bead = .008f, curl = 34f, from = 205f, span = 155f) }
/** Six places so that no petal is seen from its edge, from the back to the front. */
private val SIX_AROUND = floatArrayOf(90f, 34f, 146f, -26f, 206f, 270f)
private val DOGTOOTH = Flower(Ring(6, 1.1f, .15f, 96f, 172f, POINT, at = SIX_AROUND, throat = .3f), tilt = 14f, calyx = false) { head, s ->
    stamens(head, 6, s * .62f, 14f, main, main, bead = .024f)
}
private val ADONIS = Flower(
    Ring(10, 1f, .25f, 74f, 52f, OVAL), Ring(9, .82f, .22f, 56f, 34f, OVAL, step = .5f), tilt = 50f, foot = .12f,
) { head, s ->
    stamens(head, 12, s * .34f, 50f, core, core, bead = .018f)
    disc(head, s * .16f, FRESH, dots = 6)
}
private val CAMELLIA = Flower(
    Ring(5, 1f, .6f, 80f, 70f, NOTCH), Ring(5, .72f, .42f, 70f, 56f, NOTCH, step = .5f), tilt = 56f,
) { head, s -> stamens(head, 16, s * .42f, 22f, CREAM, core, bead = .022f) }
private val BALLOON_FLOWER = Flower(Ring(5, 1f, .52f, 66f, 90f, STAR, throat = .62f), tilt = 60f) { head, s ->
    stamens(head, 5, s * .34f, 60f, WHITE, WHITE, bead = .02f)
    disc(head, s * .07f, core)
}
private val TULIP = Flower(
    Ring(3, .98f, .42f, 40f, -2f, CUPPED, at = floatArrayOf(28f, 152f, 270f), glow = true),
    Ring(3, 1.06f, .42f, 34f, -4f, CUPPED, at = floatArrayOf(90f, 208f, 332f), glow = true), tilt = 12f, calyx = false,
)
private val SUNFLOWER = Flower(
    Ring(18, 1f, .14f, 74f, 92f, POINT), Ring(18, .9f, .13f, 62f, 80f, POINT, step = .5f), tilt = 66f, foot = .36f, calyx = false,
) { head, s ->
    disc(head, s * .5f, hue.core, dots = 26)
    if (rich) disc(head, s * .24f, AMBER, dots = 9)
}
private val ROSE_BLOOM = Flower(
    Ring(5, 1f, .56f, 72f, 100f, ROUND), Ring(5, .84f, .5f, 60f, 74f, ROUND, step = .5f), Ring(3, .66f, .46f, 44f, 62f, ROUND, step = .2f), tilt = 46f,
) { head, s -> rosette(head, s * .5f) }
private val PEONY = Flower(
    Ring(8, 1f, .44f, 90f, 78f, RUFFLE), Ring(8, .86f, .42f, 72f, 62f, RUFFLE, step = .5f), Ring(7, .7f, .38f, 56f, 50f, RUFFLE), tilt = 42f,
) { head, s -> rosette(head, s * .5f, waves = 11) }
private val STAR_RAYS = floatArrayOf(90f, 162f, 18f, 234f, 306f)
private val MORNING_GLORY = Flower(
    Ring(5, 1f, .6f, 78f, 90f, WEDGE, at = STAR_RAYS),
    Ring(5, .93f, .09f, 78f, 90f, POINT, at = STAR_RAYS, ink = Ink.ACCENT, edged = false), tilt = 60f, calyx = false,
) { head, s -> disc(head, s * .15f, WHITE) }
private val DAFFODIL = Flower(Ring(6, 1f, .36f, 84f, 94f, OVAL), tilt = 50f, calyx = false) { head, s ->
    cup(head, s * .2f, s * .4f, s * .75f, hue.accent, core)
}
private val HOLLYHOCK = Flower(Ring(5, 1f, .66f, 74f, 88f, RUFFLE, throat = .36f), tilt = 68f, calyx = false) { head, s ->
    stamens(head, 6, s * .3f, 14f, CREAM, core, bead = .022f)
}
private val PLUM = Flower(Ring(5, 1f, .52f, 80f, 86f, ROUND), tilt = 66f, calyx = false) { head, s ->
    stamens(head, 10, s * .6f, 62f, main, core, bead = .011f)
    disc(head, s * .12f, core)
}
private val POPPY = Flower(
    Ring(2, 1f, .74f, 72f, 62f, RUFFLE, at = floatArrayOf(4f, 176f), throat = .3f, throatInk = Ink.ACCENT),
    Ring(2, .98f, .78f, 68f, 52f, RUFFLE, at = floatArrayOf(90f, 270f), throat = .3f, throatInk = Ink.ACCENT), tilt = 54f,
) { head, s ->
    stamens(head, 16, s * .36f, 58f, INK, INK, bead = .016f)
    disc(head, s * .15f, FRESH, dots = 5)
}
private val LOTUS = Flower(
    Ring(8, 1f, .28f, 84f, 48f, POINT), Ring(8, .96f, .27f, 60f, 20f, POINT, step = .5f),
    // The front is left open so that the seed head shows.
    Ring(5, .84f, .25f, 36f, 0f, POINT, at = floatArrayOf(90f, 40f, 140f, 190f, -10f)), tilt = 34f, calyx = false,
) { head, s ->
    stamens(head, 14, s * .34f, 50f, core, core, bead = .014f)
    disc(head, s * .2f, FRESH, dots = 7, lift = s * .16f)
}
private val WATER_LILY = Flower(
    Ring(10, 1f, .17f, 84f, 64f, POINT, step = .5f), Ring(9, .92f, .16f, 64f, 42f, POINT), Ring(8, .74f, .14f, 42f, 20f, POINT, step = .5f), tilt = 34f, calyx = false,
) { head, s -> stamens(head, 14, s * .3f, 32f, core, core, bead = .022f) }
private val IRIS = Flower(
    Ring(3, 1f, .36f, 66f, 158f, ROUND, at = floatArrayOf(192f, -12f, 270f), throat = .5f, throatInk = Ink.ACCENT, veins = true),
    Ring(3, .86f, .3f, 30f, -8f, OVAL, at = floatArrayOf(90f, 205f, 335f)), tilt = 26f, calyx = false,
)
private val CACTUS_FLOWER = Flower(
    Ring(12, 1f, .18f, 70f, 58f, POINT), Ring(9, .8f, .16f, 46f, 34f, POINT, step = .5f), tilt = 36f,
) { head, s -> stamens(head, 9, s * .36f, 28f, core, core, bead = .016f) }
private val PEAR_FLOWER = Flower(
    Ring(7, 1f, .4f, 66f, 44f, ROUND), Ring(5, .78f, .34f, 44f, 20f, ROUND, step = .5f), tilt = 30f,
) { head, s -> stamens(head, 9, s * .5f, 24f, core, core, bead = .016f) }
private val MOTH_ORCHID = Flower(
    Ring(3, 1.05f, .3f, 88f, 92f, OVAL, at = floatArrayOf(90f, 222f, 318f)),
    Ring(2, 1.05f, .5f, 86f, 92f, ROUND, at = floatArrayOf(16f, 164f), veins = true),
    Ring(1, .55f, .26f, 70f, 40f, TOOTH, at = floatArrayOf(270f), ink = Ink.ACCENT), tilt = 72f, calyx = false,
) { head, s -> disc(head, s * .12f, core) }
private val TRAP_FLOWER = Flower(Ring(5, 1f, .4f, 76f, 84f, ROUND, ink = Ink.ACCENT), tilt = 58f, calyx = false) { head, s ->
    disc(head, s * .18f, FRESH)
}

// ---------------------------------------------------------------- leaves

private val DANDELION_LEAF = Leaf(toothed(5, .62f, back = .06f, belly = .72f), .24f, GREEN)
private val COSMOS_LEAF = Leaf(OVAL, .1f, GREEN, leaflets = 9, threads = true)
private val VIOLET_LEAF = Leaf(HEART, .32f, GREEN, petiole = .4f)
private val PINK_LEAF = Leaf(BLADE, .1f, SAGE)
private val PASQUE_LEAF = Leaf(toothed(2, .5f), .34f, SAGE, petiole = .25f, leaflets = 7)
private val CLOVER_LEAF = Leaf(NOTCH, .44f)
private val DAISY_LEAF = Leaf(toothed(3, .42f, back = -.05f), .24f, GREEN)
private val WILLOW_LEAF = Leaf(POINT, .15f, GREEN)
private val RAPE_LEAF = Leaf(BROAD, .24f, SAGE)
private val THISTLE_LEAF = Leaf(toothed(6, .66f, back = -.04f), .24f, TEAL)
private val GRASS = Leaf(BLADE, .055f, FRESH)
private val REED = Leaf(BLADE, .032f, OLIVE)
private val VALLEY_LEAF = Leaf(BROAD, .24f, DEEP)
private val AZALEA_LEAF = Leaf(OVAL, .3f, FRESH)
private val FAWN_LEAF = Leaf(BROAD, .22f, TEAL, mottled = true)
private val HEART_VINE_LEAF = Leaf(toothed(2, .34f), .4f, SAGE, petiole = .25f, leaflets = 5)
private val BERRY_LEAF = Leaf(toothed(5, .2f), .36f, GREEN, petiole = .3f, leaflets = 3)
private val ADONIS_LEAF = Leaf(toothed(3, .6f), .3f, GREEN, petiole = .15f, leaflets = 9)
private val LILY_LEAF = Leaf(POINT, .13f, GREEN)
private val CAMELLIA_LEAF = Leaf(POINT, .33f, DEEP)
private val BELL_LEAF = Leaf(toothed(6, .13f, belly = .4f), .32f, TEAL)
private val TULIP_LEAF = Leaf(BLADE, .13f, TEAL)
private val SUN_LEAF = Leaf(HEART, .4f, GREEN, petiole = .22f)
private val ROSE_LEAF = Leaf(toothed(5, .16f, belly = .42f), .34f, DEEP, petiole = .28f, leaflets = 5)
private val HYDRANGEA_LEAF = Leaf(toothed(8, .1f, belly = .45f), .36f, GREEN)
private val PEONY_LEAF = Leaf(POINT, .34f, GREEN, petiole = .16f, leaflets = 3)
private val LAVENDER_LEAF = Leaf(BLADE, .06f, SAGE)
private val GLORY_LEAF = Leaf(HEART, .5f, GREEN, petiole = .3f)
private val STRAP_LEAF = Leaf(BLADE, .055f, TEAL)
private val HOLLYHOCK_LEAF = Leaf(toothed(3, .3f, belly = .35f), .52f, GREEN, petiole = .3f)
private val CREST_LEAF = Leaf(POINT, .2f, GREEN)
private val POPPY_LEAF = Leaf(toothed(4, .6f), .22f, SAGE)
private val IRIS_LEAF = Leaf(BLADE, .06f, TEAL)
private val CATTAIL_LEAF = Leaf(BLADE, .035f, GREEN)
private val FORGET_LEAF = Leaf(OVAL, .2f, GREEN)
private val PARADISE_LEAF = Leaf(OVAL, .26f, TEAL, petiole = .45f)
private val ANTHURIUM_LEAF = Leaf(HEART, .42f, DEEP, petiole = .45f)
private val ORCHID_LEAF = Leaf(OVAL, .2f, DEEP)

// ---------------------------------------------------------------- plants with their own shape

/** Runs [place] for [n] points along a stalk with (x, y, heading, side, share of the way 0..1, index). */
private inline fun along(s: Stalk, n: Int, from: Float, to: Float, place: (Float, Float, Float, Int, Float, Int) -> Unit) {
    for (i in 0 until n) {
        val k = if (n == 1) 0f else i / (n - 1f)
        val t = lerp(from, to, k)
        place(s.x(t), s.y(t), s.turn(t.coerceAtMost(.99f)), if (i % 2 == 0) 1 else -1, k, i)
    }
}

/** Heads of yellow crosses around a tuft of green buds. */
private fun Pen.rapeseed() {
    val all = stalks(arrayOf(Spot(0f, .8f, 3f), Spot(-.22f, .65f, -16f), Spot(.22f, .58f, 18f)), Spot(-.12f, .45f, -20f), fork = .34f)
    leavesOn(all[0], RAPE_LEAF, 5, .08f, .6f, .32f, angle = 52f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .02f, .012f, SAGE)
        val open = opening(j, all.size)
        val scale = h * (if (j == 0) 1f else .8f) * swell
        bud(s.x3, s.y3, .16f, s.turn(.99f), open) {
            val n = if (j == 0) 11 else 8
            // The ring around the bottom opens first. The tuft in the middle stays closed.
            for (i in n - 1 downTo 0) {
                val o = ease(0f, 1f, stage(n - 1 - i, n, open))
                if (o == 0f) continue
                val r = sqrt((i + .3f) / n) * .15f * scale * o
                val a = i * 137.5f + 40
                val x = s.x3 + r * cosD(a)
                val y = s.y3 + r * sinD(a) * .78f - .045f * scale
                moveTo(s.x(.88f), s.y(.88f))
                lineTo(x, y)
                stroke(SAGE.deep, h * .006f)
                floret(x, y, .066f * scale * o, 4, 45 + jitter(i + 40 * j, 22f), mix(main.deep, main.base, .85f + jitter(i, .15f)), FRESH.base, eye = .2f, plump = 1.6f)
            }
            val tuft = scale * ease(.3f, 1f, open)
            for (k in 0..5) {
                val r = if (k == 0) 0f else .021f * tuft
                circle(s.x3 + r * cosD(k * 72f), s.y3 - .065f * scale + r * sinD(k * 72f), .013f * tuft)
            }
            paint(FRESH.base, GREEN.deep, hair)
        }
    }
    sprout(all[0])
}

/** White balls over three-part leaves. */
private fun Pen.clover() {
    val leafSpots = listOf(
        Spot(-.255f, .3f, -28f, .145f), Spot(.26f, .34f, 24f, .15f), Spot(-.1f, .44f, -8f, .15f),
        Spot(.12f, .2f, 22f, .13f), Spot(-.2f, .14f, -44f, .12f),
    )
    val heads = stalks(arrayOf(Spot(.03f, .74f, 4f), Spot(-.2f, .54f, -12f)), Spot(.25f, .5f, 16f), fork = 0f)
    for ((i, spot) in leafSpots.withIndex()) {
        val s = stem(i + 1, leafSpots.size + 1, spot.x, spot.y, spot.turn)
        draw(s, .012f, .009f)
        val size = h * spot.size * ease(.15f, .8f, growth)
        for (k in intArrayOf(-1, 1, 0)) {
            val turn = spot.turn + k * 105f
            leaf(CLOVER_LEAF, s.x3, s.y3, turn, size)
            frame(s.x3, s.y3, turn, size, size * CLOVER_LEAF.width)
            goTo(.42f, -.66f); drawTo(.66f, 0f); drawTo(.42f, .66f)
            stroke(FRESH.base, h * .009f)
        }
    }
    for ((i, s) in heads.withIndex().reversed()) {
        draw(s, .016f, .013f)
        val open = opening(i, heads.size)
        val r = h * (if (i == 0) .14f else .115f) * swell
        val o = ease(0f, 1f, open)
        val turn = s.turn(.99f)
        bud(s.x3, s.y3, .16f, turn, open) {
            // Four rings of florets, from the wide one at the back to the tuft in front.
            for (ring in 0..3) {
                val n = intArrayOf(17, 13, 9, 5)[ring]
                val reach = r * floatArrayOf(1.05f, .82f, .58f, .34f)[ring] * lerp(.35f, 1f, o)
                val lift = r * lerp(.36f, .72f + .07f * ring, o)
                for (k in 0 until n) {
                    frame(s.x3 + lift * sinD(turn), s.y3 - lift * cosD(turn), turn + (k + .5f * (ring % 2)) * 360f / n, reach, r * .13f)
                    trace(STRAP)
                }
                paint(mix(hue.accent.deep, main.base, .4f + .2f * ring), main.edge, hair)
            }
        }
    }
    sprout(heads[0])
}

/** Purple tufts on prickly green globes. */
private fun Pen.thistle() {
    val all = stalks(arrayOf(Spot(0f, .72f, 3f), Spot(-.22f, .56f, -20f), Spot(.22f, .5f, 22f)), Spot(.12f, .34f, 30f), fork = .3f)
    leavesOn(all[0], THISTLE_LEAF, 6, .04f, .72f, .36f, angle = 62f, curl = 18f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .024f, .017f, TEAL)
        val turn = s.turn(.99f)
        val open = opening(i, all.size)
        val o = ease(0f, 1f, open)
        val size = h * floatArrayOf(.16f, .125f, .115f, .1f)[i] * swell * lerp(.5f, 1f, o)
        bud(s.x3, s.y3, .14f, turn, open) { thistleHead(s.x3, s.y3, turn, size, o) }
    }
    sprout(all[0])
}

private fun Pen.thistleHead(x0: Float, y0: Float, turn: Float, size: Float, open: Float) {
    for (layer in 0..1) {
        val n = 17 - 5 * layer
        frame(x0, y0, turn, size, size)
        val x = fx(.55f, 0f); val y = fy(.55f, 0f)
        for (k in 0 until n) {
            val a = lerp(-1f, 1f, k / (n - 1f)) * lerp(10f, 62f - 16 * layer, open)
            val reach = size * lerp(.55f, 1.22f - .12f * layer, open) * (1 + jitter(k + 8 * layer, .08f))
            frame(x, y, turn + a, reach, reach * .06f, curl = a * .3f)
            trace(STRAP)
        }
        paint(if (layer == 0) main.deep else main.base, main.edge)
    }
    frame(x0 - size * .1f * sinD(turn), y0 + size * .1f * cosD(turn), turn, size * .95f, size * .45f)
    trace(FAT)
    paint(TEAL.base, TEAL.edge)
    for (row in 0..2) for (k in -2..2) {
        val at = .2f + row * .26f
        goTo(at, k * .36f); drawTo(at + .16f, k * .4f)
    }
    stroke(TEAL.edge, h * .007f)
}

/** Nodding ears full of bristles, plump as a puppy's tail. */
private fun Pen.foxtail() {
    val all = stalks(arrayOf(Spot(.16f, .9f, 66f), Spot(-.27f, .66f, -92f), Spot(.31f, .5f, 98f)), Spot(-.12f, .93f, -40f), fork = 0f)
    leavesAtFoot(GRASS, 6, .46f, 62f, curl = 36f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .014f, .009f, GREEN)
        val open = opening(i, all.size)
        val size = h * swell * lerp(.5f, 1f, open) * if (i == 0) 1f else .86f
        sheath(s, .1f, open, .56f) { from ->
            fun plump(k: Float) = sqrt(sinD(180f * (.03f + .94f * k)))
            fun bristles(n: Int, start: Float, reach: Float, angle: Float) = along(s, n, from + .01f, 1f) { x, y, turn, _, k, j ->
                for (side in intArrayOf(-1, 1)) {
                    val w = side * start * size * plump(k)
                    val a = turn + side * angle * (1 - .4f * k) + jitter(j + 40 * side, 10f)
                    val fromX = x + w * cosD(turn); val fromY = y + w * sinD(turn)
                    moveTo(fromX, fromY); lineTo(fromX + reach * size * sinD(a), fromY - reach * size * cosD(a))
                }
            }
            bristles(24, .03f, .072f, 42f)
            stroke(main.deep, h * .006f)
            ribbon(s, from, 1f) { k -> size * .05f * plump(k) }
            paint(main.base, main.edge, hair)
            // rows of seeds
            bristles(11, .03f, .03f, 26f)
            bristles(11, .008f, .03f, 14f)
            stroke(main.deep, h * .008f)
        }
    }
    sprout(all[0])
}

/** Fans of silky tassels that all lean one way. */
private fun Pen.silverGrass() {
    val all = stalks(arrayOf(Spot(.03f, .56f, 6f), Spot(-.2f, .43f, -16f)), Spot(.15f, .33f, 10f), fork = 0f)
    leavesAtFoot(REED, 7, .5f, 64f, curl = 44f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .014f, .01f, OLIVE)
        val open = opening(i, all.size)
        val o = ease(0f, 1f, open)
        val size = h * swell * if (i == 0) 1f else .72f
        val turn = s.turn(.99f)
        bud(s.x3, s.y3, .12f, turn, open) {
            val n = 7
            // From the lowest tassel, which hangs over most, to the upright one at the back.
            for (k in n - 1 downTo 0) {
                val fan = k / (n - 1f)
                val reach = size * lerp(.06f, .36f + .1f * sinD(180f * fan), o)
                fun tassel(width: Float, hairs: Float, color: Color) {
                    frame(s.x3, s.y3, turn + lerp(-34f, 38f, fan) * o, reach, reach, curl = lerp(24f, 78f, fan) * o)
                    midline(0f, 1f)
                    for (b in 2..10) for (side in intArrayOf(-1, 1)) { goTo(b * .095f, 0f); drawTo(b * .095f + .08f, side * hairs) }
                    stroke(color, size * width)
                }
                tassel(.017f, .042f, main.deep)
                tassel(.008f, .034f, main.base)
            }
        }
    }
    sprout(all[0])
}

/** A bell hanging from (x,y). [size] in px. */
private fun Pen.bell(x: Float, y: Float, turn: Float, size: Float, open: Float) {
    if (size < 1f) return
    val f = lerp(.5f, 1.12f, open)
    frame(x, y, turn, size, size * .52f)
    goTo(0f, 0f)
    curveTo(0f, .8f, .25f, 1f, .58f, .95f)
    curveTo(.8f, .92f, .86f, f, 1f, f)
    curveTo(1.1f, f * .85f, 1.06f, f * .5f, 1f, f * .36f)
    curveTo(1.14f, f * .22f, 1.14f, -f * .22f, 1f, -f * .36f)
    curveTo(1.06f, -f * .5f, 1.1f, -f * .85f, 1f, -f)
    curveTo(.86f, -f, .8f, -.92f, .58f, -.95f)
    curveTo(.25f, -1f, 0f, -.8f, 0f, 0f)
    close()
    paint(main.base, main.edge)
    goTo(.12f, -.62f)
    curveTo(.4f, -.78f, .7f, -.7f, .92f, -.8f * f)
    curveTo(.8f, -.4f, .4f, -.3f, .12f, -.62f)
    close()
    paint(main.deep)
}

private fun Pen.lilyOfTheValley() {
    val young = ease(.05f, .75f, growth)
    val all = listOf(stem(0, 2, .31f, .6f, 128f, out = -16f, arc = .62f)) +
        if (rich) listOf(stem(1, 2, -.32f, .46f, -128f, out = 10f, arc = .6f)) else emptyList()
    leaf(VALLEY_LEAF, base.x, base.y, -32f + sway * 4, h * .68f * young, curl = 6f)
    leaf(VALLEY_LEAF, base.x, base.y, 36f + sway * 4, h * .5f * young, curl = 20f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .018f, .009f)
        val open = opening(j, all.size)
        val side = if (j == 0) 1 else -1
        sheath(s, .1f, open, .26f) { free ->
            along(s, 5, .42f, .98f) { x, y, _, zigzag, k, i ->
                val o = ease(free, free + .14f, lerp(.42f, .98f, k))
                val size = h * (if (j == 0) .118f else .1f) * (1 - .3f * k) * o * lerp(.6f, 1f, open) * swell
                if (size > 1f) {
                    // On the steep part of the stalk the bells hang to its left and right.
                    val out = side * h * (.036f + if (zigzag > 0) .012f else -.075f) * (1 - k) * (1 - k)
                    moveTo(x, y); quadTo(x + out, y - h * .01f, x + out, y + h * .03f)
                    stroke(GREEN.deep, h * .008f)
                    bell(x + out, y + h * .026f, 180f - side * 6f + jitter(i, 6f) - sway * 8, size, o * open)
                }
            }
        }
    }
    sprout(all[0])
}

/** Pink hearts on a bowing stalk. */
private fun Pen.bleedingHeart() {
    val all = listOf(stem(0, 2, .36f, .66f, 116f, foot = -.05f, out = -20f, arc = .6f)) +
        if (rich) listOf(stem(1, 2, -.3f, .5f, -118f, foot = -.05f, out = -4f, arc = .56f)) else emptyList()
    leavesOn(all[0], HEART_VINE_LEAF, 4, .02f, .34f, .5f, angle = 62f, curl = 16f, taper = .25f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .02f, .009f, COPPER)
        val open = opening(j, all.size)
        sheath(s, .1f, open, .26f) { free ->
            along(s, 5, .45f, .99f) { x, y, _, _, k, i ->
                val o = ease(free, free + .14f, lerp(.45f, .99f, k))
                val size = h * (if (j == 0) .14f else .11f) * (1 - .36f * k) * o * lerp(.6f, 1f, open) * swell
                if (size > 1f) {
                    val top = y + h * (.03f + .02f * (i % 2))
                    moveTo(x, y); lineTo(x, top)
                    stroke(COPPER.deep, h * .007f)
                    heart(x, top, 180f + jitter(i, 7f) - sway * 8, size, o * open)
                }
            }
        }
    }
    sprout(all[0])
}

private fun Pen.heart(x: Float, y: Float, turn: Float, size: Float, open: Float) {
    // The white inner petals drop out of the heart when it opens.
    frame(x, y, turn, size * lerp(.8f, 1.35f, open), size * .2f)
    trace(PAD)
    paint(hue.accent.base, hue.accent.edge)
    frame(x, y, turn, size, size * .5f)
    val flick = lerp(.1f, .5f, open)
    goTo(.04f, 0f)
    curveTo(-.12f, .5f, .02f, 1.1f, .4f, .96f)
    curveTo(.7f, .84f, .86f, .4f, .9f, flick)
    curveTo(.86f, .2f, .84f, .1f, .8f, 0f)
    curveTo(.84f, -.1f, .86f, -.2f, .9f, -flick)
    curveTo(.86f, -.4f, .7f, -.84f, .4f, -.96f)
    curveTo(.02f, -1.1f, -.12f, -.5f, .04f, 0f)
    close()
    paint(main.base, main.edge)
    goTo(.08f, 0f); curveTo(.3f, .12f, .6f, .1f, .8f, 0f)
    stroke(main.deep, h * .007f)
}

/**
 * A twig: a main branch to [top] with side branches, and [flower]s at the given [places] along each of them.
 * The number of a side branch is where it leaves the main one, or its distance from the middle if [fromSoil].
 */
private fun Pen.twig(
    flower: Flower, size: Float, top: Spot, sides: List<Pair<Float, Spot>>, places: FloatArray, leaf: Leaf? = null, leaves: Int = 0, leafSize: Float = 0f,
    fromSoil: Boolean = false, bark: Tone = BARK, w0: Float = .034f, w1: Float = .012f,
) {
    val n = sides.size + 1
    val first = stem(0, n, top.x, top.y, top.turn, out = -top.turn * .8f)
    val all = listOf(first) + sides.mapIndexed { i, (t, spot) ->
        if (fromSoil) stem(i + 1, n, spot.x, spot.y, spot.turn, foot = t, out = spot.turn * .3f) else branch(first, t, i + 1, n, spot.x, spot.y, spot.turn)
    }
    for ((i, s) in all.withIndex().reversed()) draw(s, if (i == 0) w0 else lerp(w1, w0, .45f), w1, bark)
    sprout(first)
    if (leaf != null) for (s in all) leavesOn(s, leaf, leaves, .3f, .96f, leafSize, angle = 48f, taper = .2f)
    val count = all.size * places.size
    var i = 0
    for ((j, s) in all.withIndex().reversed()) for (at in places) {
        val side = if (i % 2 == 0) 1 else -1
        val end = at > .95f
        if (rich || i != count - 2) {
            val turn = s.turn(at.coerceAtMost(.99f)) + if (end) 0f else side * 58f
            val open = opening(i, count)
            val off = if (end) 0f else h * size * lerp(.2f, .35f, open) * swell
            val x = s.x(at) + off * sinD(turn); val y = s.y(at) - off * cosD(turn)
            moveTo(s.x(at), s.y(at)); lineTo(x, y)
            stroke(bark.deep, h * .009f * swell)
            flower(flower, x, y, size * (if (end) 1f else .88f), turn, open, key = 60 * j + i)
        }
        i++
    }
}

/** A button that pushes up and opens like an umbrella. */
private fun Pen.mushroom() {
    val moss = ease(.05f, .5f, growth)
    leavesAtFoot(GRASS, 6, .2f, 66f, width = .16f)
    if (rich) cap(px(-.26f, 0f), .3f * lerp(.3f, 1f, growth), .13f, 9)
    cap(px(.235f, 0f), .38f * ease(.15f, 1f, growth), .15f, 5)
    cap(px(-.03f, 0f), .8f * lerp(.13f, 1f, growth), .37f, 0)
    leaf(GRASS, px(.06f, 0f), base.y, 24f, h * .16f * moss, 20f)
    leaf(GRASS, px(-.1f, 0f), base.y, -20f, h * .13f * moss, -20f)
}

/** Adds the dome of a mushroom cap to the path; [lip] is how much its lower edge arches up. */
private fun Pen.dome(x: Float, y: Float, half: Float, tall: Float, lip: Float) {
    moveTo(x - half, y)
    cubicTo(x - half * 1.02f, y - tall * .72f, x - half * .58f, y - tall, x, y - tall)
    cubicTo(x + half * .58f, y - tall, x + half * 1.02f, y - tall * .72f, x + half, y)
    cubicTo(x + half * .6f, y - lip, x - half * .6f, y - lip, x - half, y)
    close()
}

private fun Pen.cap(x: Float, tall: Float, half: Float, key: Int) {
    if (tall < .02f) return
    val scale = tall / if (key == 0) .8f else half * 2.3f
    val o = ease(0f, 1f, stage(key, 10, bloom))
    val lean = sway * .06f * tall * h
    val w = h * scale * half * lerp(.42f, 1f, o)
    val dome = h * scale * half * lerp(1f, .82f, o)
    val y = base.y - h * tall + dome
    val cx = x + lean
    val s = stalk(x, base.y, cx, y, 0f, 0f)
    // gills
    val lip = w * lerp(.1f, .2f, o)
    ellipse(cx, y, w * .93f, lip)
    paint(CREAM.deep, CREAM.edge)
    for (k in -5..5) { moveTo(cx + k * w * .05f, y); lineTo(cx + k * w * .165f, y + lip * sqrt(1 - k * k * .0272f) * .9f) }
    stroke(CREAM.edge, h * .004f)
    // foot
    val thick = h * scale * half * .27f
    ribbon(s, 0f, 1f) { t -> thick * (1.35f - .5f * ease(0f, .5f, t)) }
    paint(CREAM.base, CREAM.edge)
    ribbon(s, 0f, 1f, right = -.2f) { t -> thick * (1.3f - .5f * ease(0f, .5f, t)) }
    paint(WHITE.base)
    if (o > .1f) {
        // the skirt: the torn veil that joined cap and foot
        val top = y + lip * .7f; val low = top + thick * 1.05f * o; val flare = thick * lerp(1f, 1.75f, o)
        moveTo(cx - thick * .86f, top)
        quadTo(cx - thick * .95f, lerp(top, low, .6f), cx - flare, low)
        for (k in 0..4) {
            val from = lerp(-flare, flare, k / 5f); val to = lerp(-flare, flare, (k + 1) / 5f)
            val sag = thick * .3f * (1 - abs(k - 2) * .3f)
            quadTo(cx + (from + to) / 2, low + sag * 1.6f, cx + to, low + if (k == 4) 0f else sag * .5f)
        }
        quadTo(cx + thick * .95f, lerp(top, low, .6f), cx + thick * .86f, top)
        close()
        paint(WHITE.base, CREAM.edge)
        for (k in -1..1) { moveTo(cx + k * thick * .5f, lerp(top, low, .25f)); lineTo(cx + k * thick * .8f, lerp(top, low, .85f)) }
        stroke(CREAM.deep, h * .005f)
    }
    // cap
    dome(cx, y, w, dome, lip * .55f)
    paint(main.base, main.edge)
    // shade along the right and lower edge
    moveTo(cx + w, y)
    cubicTo(cx + w * 1.02f, y - dome * .7f, cx + w * .62f, y - dome, cx + w * .2f, y - dome)
    cubicTo(cx + w * .8f, y - dome * .7f, cx + w * .8f, y - lip, cx - w * .5f, y - lip * .7f)
    quadTo(cx, y - lip * 1.1f, cx + w, y)
    close()
    paint(mix(main.deep, main.base, .35f))
    // white flecks: across, up, size
    val warts = floatArrayOf(
        0f, .74f, .12f, -.42f, .52f, .1f, .4f, .56f, .1f, -.7f, .2f, .07f,
        .04f, .36f, .11f, .72f, .24f, .075f, -.34f, .16f, .06f, .36f, .14f, .06f,
    )
    for (i in warts.indices step 3) {
        val u = warts[i]; val v = warts[i + 1]; val r = warts[i + 2] * w * lerp(.5f, 1f, o)
        val px = cx + u * w; val py = y - lip * .3f - v * dome
        ellipse(px, py, r * (1 - .35f * abs(u)), r * .8f)
    }
    paint(hue.accent.base, hue.accent.edge)
}

/** Fronds that uncurl from tight spirals. */
private fun Pen.fern() {
    val turns = floatArrayOf(-58f, 56f, -34f, 34f, -9f, 14f)
    val sizes = floatArrayOf(.46f, .44f, .68f, .66f, .94f, .84f)
    val n = if (rich) 6 else 5
    for (i in 0 until n) {
        val o = ease(0f, 1f, opening(i, n))
        val g = if (i == 4) lerp(.14f, 1f, growth) else stage(i, n, growth)
        if (g > .03f) frond(turns[i] * .55f + jitter(i, 4f) + sway * 6, turns[i] * .75f, h * sizes[i] * g, o, i)
    }
}

private fun Pen.frond(turn: Float, curl: Float, length: Float, open: Float, key: Int) {
    val steps = 17
    val xs = FloatArray(steps + 1); val ys = FloatArray(steps + 1); val turns = FloatArray(steps + 1)
    xs[0] = base.x + h * if (key % 2 == 0) -.012f else .012f; ys[0] = base.y; turns[0] = turn
    val coil = (1 - open) * 620f * if (curl < 0) -1 else 1
    for (i in 1..steps) {
        val k = i / steps.toFloat()
        // Closed fronds stand on a straight stalk, only the upper part is rolled up.
        val rolled = ((k - .5f) / .5f).coerceAtLeast(0f)
        turns[i] = turn + curl * k * k * open + coil * rolled * rolled
        val step = length / steps * (1 - .5f * (1 - open) * rolled)
        xs[i] = xs[i - 1] + step * sinD(turns[i])
        ys[i] = ys[i - 1] - step * cosD(turns[i])
    }
    for (side in intArrayOf(-1, 1)) {
        for (i in 3 until steps) {
            val k = (i - 3f) / (steps - 3)
            val reach = length * .3f * (1 - k) * (.55f + 1.4f * k) * lerp(.12f, 1f, open) + h * .012f
            frame(xs[i], ys[i], turns[i] + side * lerp(24f, 68f, open), reach, length * .021f * lerp(.5f, 1f, open), curl = -side * 26f)
            trace(BLADE)
        }
        paint(if (side == 1) main.base else mix(main.base, main.deep, .5f), mix(main.deep, main.edge, open), hair)
    }
    for (i in 0..steps) if (i == 0) moveTo(xs[0], ys[0]) else lineTo(xs[i], ys[i])
    stroke(mix(main.deep, main.edge, open), h * lerp(.022f, .01f, open))
}

/** Red spider lily: a leafless stalk with a crown of curling ribbons and long stamens. */
private fun Pen.spiderLily() {
    val all = stalks(arrayOf(Spot(.01f, .6f, 2f)), Spot(-.165f, .32f, -14f), fork = 0f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .026f, .018f, GREEN)
        val open = opening(j, all.size)
        val scale = if (j == 0) 1f else .55f
        val top = s.turn(.99f)
        bud(s.x3, s.y3, .2f * scale, top, open) { spiderCrown(s.x3, s.y3, top, scale, ease(0f, 1f, open)) }
    }
    sprout(all[0])
}

private fun Pen.spiderCrown(x: Float, y: Float, turn: Float, scale: Float, open: Float) {
    val size = h * scale * swell
    val florets = 6
    fun heading(i: Int) = lerp(-84f, 84f, i / (florets - 1f)) * lerp(.1f, 1f, open)
    fun eachStamen(place: () -> Unit) {
        for (i in 0 until florets) for (k in -1..1) {
            val a = heading(i) + k * 14f * open
            frame(x, y, turn + a, size * lerp(.1f, .41f, open), 1f, curl = (if (a > 0) -1 else 1) * 44f * open)
            place()
        }
    }
    // The threads have a rim, so that white ones show on snow.
    eachStamen { midline(0f, 1f) }
    stroke(mix(main.deep, main.edge, .5f), h * .012f * scale)
    eachStamen { midline(0f, 1f) }
    stroke(main.base, h * .006f * scale)
    eachStamen { circle(fx(1f, 0f), fy(1f, 0f), h * .0105f * scale) }
    paint(core.base, core.edge, hair)
    // Every ribbon runs outwards and rolls back at its tip. The outer florets lie behind the ones in the middle.
    for (i in intArrayOf(0, 5, 1, 4, 2, 3)) {
        for (k in intArrayOf(-3, 3, -1, 1)) {
            val a = heading(i) + k * 13f * open
            val side = if (abs(a) < 8f) k else if (a < 0) -1 else 1
            frame(x, y, turn + a, size * lerp(.1f, .39f - .014f * abs(k), open), size * .0155f, curl = (if (side < 0) -1 else 1) * lerp(4f, 104f, open))
            trace(STRAP)
        }
        paint(if (i % 2 == 0) main.base else mix(main.deep, main.base, .4f), main.edge, hair)
    }
}

/** Tiger lily: nodding turbans of spotted petals. */
private fun Pen.tigerLily() {
    val all = stalks(arrayOf(Spot(.16f, .735f, 166f), Spot(-.19f, .57f, -166f)), Spot(.24f, .4f, 166f), fork = .5f)
    leavesOn(all[0], LILY_LEAF, 9, .06f, .74f, .3f, angle = 60f)
    for (s in all.reversed()) draw(s, .022f, .013f)
    // The black bulbs in the corners of the leaves.
    val bulb = h * .0115f * ease(.5f, 1f, growth)
    if (bulb > .5f) {
        along(all[0], 6, .06f, .485f) { x, y, _, side, _, _ -> circle(x + side * h * .016f, y - h * .014f, bulb) }
        paint(INK.base, INK.edge, hair)
    }
    sprout(all[0])
    for ((i, s) in all.withIndex().reversed()) {
        val open = opening(i, all.size)
        val turn = s.turn(.99f)
        bud(s.x3, s.y3, .24f, turn, open) { turban(s.x3, s.y3, turn, h * swell * floatArrayOf(.35f, .3f, .22f)[i], ease(0f, 1f, open)) }
    }
}

/** A lily seen from the side whose petals roll back to the stalk. */
private fun Pen.turban(x: Float, y: Float, turn: Float, size: Float, open: Float) {
    for (pass in 0..1) for (k in 0..5) {
        frame(x, y, turn + (k - 2.5f) * 11f * open, size * lerp(.3f, .84f - .03f * abs(k - 2.5f), open), 1f, curl = (k - 2.5f) * 9f * open)
        if (pass == 0) midline(0f, 1f) else ellipse(fx(1f, 0f), fy(1f, 0f), h * .015f, h * .009f)
        if (k == 5) if (pass == 0) stroke(mix(main.deep, main.edge, .6f), h * .007f) else paint(COPPER.base, COPPER.edge)
    }
    // Heading from the axis, roll and length of the petals on each side, from the back to the front.
    for ((away, roll, share) in arrayOf(floatArrayOf(132f, 30f, .84f), floatArrayOf(88f, 78f, 1.06f), floatArrayOf(46f, 96f, .98f))) for (side in intArrayOf(-1, 1)) {
        frame(x, y, turn + side * lerp(4f, away, open), size * lerp(.34f, share, open), size * lerp(.1f, .15f, open), curl = side * roll * open)
        trace(CUPPED)
        paint(if (away > 100) mix(main.deep, main.base, .5f) else main.base, main.edge)
        midline(.05f, .8f)
        stroke(main.deep, h * .006f)
        for (d in 0..5) { val w = if (d % 2 == 0) .45f else -.45f; circle(fx(.2f + d * .11f, w), fy(.2f + d * .11f, w), size * .02f * open) }
        paint(main.edge)
    }
}

/** Raspberries on an arching cane. */
private fun Pen.raspberry() {
    val first = stem(0, 2, .25f, .78f, 84f, foot = -.04f, out = -12f, arc = .5f)
    val all = listOf(first, branch(first, .26f, 1, 2, -.31f, .56f, -96f))
    for (s in all.reversed()) draw(s, .022f, .01f, COPPER)
    sprout(first)
    leavesOn(all[0], BERRY_LEAF, 4, .2f, .93f, .4f, angle = 54f, curl = 20f, taper = .35f)
    leavesOn(all[1], BERRY_LEAF, 2, .3f, .78f, .34f, angle = 54f, curl = 20f)
    // stalk, share along it, length of the thread
    val places = arrayOf(floatArrayOf(0f, .99f, .05f), floatArrayOf(1f, .98f, .05f), floatArrayOf(0f, .7f, .1f), floatArrayOf(1f, .55f, .13f), floatArrayOf(0f, .86f, .05f))
    for ((i, place) in places.withIndex()) {
        if (i == 4 && !rich) continue
        val s = all[place[0].toInt()]
        val x = s.x(place[1]); val y = s.y(place[1]); val toX = x + h * jitter(i, .012f); val toY = y + h * place[2] * swell
        moveTo(x, y); quadTo(toX, y, toX, toY)
        stroke(GREEN.deep, h * .009f * swell)
        berry(toX, toY, h * .17f * swell * ease(.3f, .9f, growth), opening(i, places.size))
    }
}

private fun Pen.berry(x: Float, y: Float, size: Float, open: Float) {
    if (size < 1f) return
    val ripe = ease(.3f, 1f, open)
    // Berries ripen from green over pale yellow to their own colour.
    fun ripening(green: Color, pale: Color, full: Color) = if (ripe < .4f) mix(green, pale, ripe / .4f) else mix(pale, full, (ripe - .4f) / .6f)
    bud(x, y, .13f * ease(.3f, .9f, growth), 180f, open) {
        val r = size * lerp(.3f, 1f, ease(0f, 1f, open))
        val rows = intArrayOf(4, 5, 4, 3, 2)
        fun beads(shift: Float, radius: Float) {
            for (row in rows.indices) for (k in 0 until rows[row]) {
                circle(x + (k - (rows[row] - 1) / 2f) * r * .19f + r * shift, y + r * (.14f + row * .17f + shift), r * radius)
            }
        }
        beads(0f, .135f)
        paint(ripening(FRESH.base, LEMON.base, main.base), ripening(FRESH.edge, LEMON.edge, main.edge))
        beads(.025f, .07f)
        paint(ripening(FRESH.deep, LEMON.deep, main.deep))
    }
    val crown = ease(.2f, .6f, open)
    if (crown > 0f) {
        for (k in -2..2) {
            frame(x, y, 180f + k * 48f, size * .4f * crown, size * .1f * crown, curl = k * 14f)
            trace(POINT)
        }
        paint(FRESH.base, GREEN.edge)
    }
}

/** A small open flower with [petals] round petals, drawn in one go. [r] is its radius in px. With [plump] 2 the petals touch. */
private fun Pen.floret(x: Float, y: Float, r: Float, petals: Int, turn: Float, color: Color, middle: Color, eye: Float, plump: Float = 1.8f) {
    if (r < .7f) return
    for (k in 0 until petals) {
        frame(x, y, turn + k * 360f / petals, r, r * plump / petals)
        trace(PAD)
    }
    paint(color, main.edge, hair)
    dot(x, y, r * eye, middle)
}

/** A ball of small four-petalled florets. */
private fun Pen.hydrangea() {
    val all = stalks(arrayOf(Spot(0f, .59f, 2f)), Spot(-.2f, .38f, -20f), fork = .3f)
    leavesOn(all[0], HYDRANGEA_LEAF, 2, .16f, .58f, .4f, angle = 62f, curl = 24f, pairs = true, taper = .12f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .026f, .02f)
        val radius = h * (if (j == 0) .25f else .13f) * swell
        val open = opening(j, all.size)
        val turn = s.turn(.99f)
        val spread = radius * lerp(.2f, 1f, ease(0f, 1f, open))
        val cx = s.x3 + sinD(turn) * spread * .62f
        val cy = s.y3 - cosD(turn) * spread * .62f
        bud(s.x3, s.y3, .26f, turn, open) {
            val n = if (j == 0) 36 else 18
            for (i in n - 1 downTo 0) {
                val q = sqrt((i + .5f) / n)
                val a = i * 137.5f
                val r = radius * (if (j == 0) .31f else .4f) * lerp(.2f, 1f, ease(0f, 1f, stage(i, n, open))) * (1 - .25f * q)
                val lit = (.75f - .5f * q * sinD(a) + jitter(i, .18f)).coerceIn(0f, 1f)
                floret(cx + spread * q * cosD(a), cy + spread * q * sinD(a) * .86f, r, 4, i * 31f, mix(main.deep, main.base, lit), hue.accent.base, eye = .15f)
            }
        }
    }
    sprout(all[0])
}

private fun Pen.lavender() {
    val all = stalks(
        arrayOf(Spot(.01f, .92f, 2f), Spot(-.13f, .8f, -10f), Spot(.14f, .82f, 11f), Spot(-.25f, .64f, -20f), Spot(.26f, .66f, 21f)),
        extra = Spot(.07f, .68f, 6f), fork = 0f,
    )
    leavesAtFoot(LAVENDER_LEAF, 11, .36f, 62f, curl = 12f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .011f, .008f, SAGE)
        val open = opening(j, all.size)
        sheath(s, .11f, open, .42f) { free ->
            for (pass in 0..1) {
                along(s, 8, .58f, 1f) { x, y, turn, _, k, _ ->
                    val r = h * .062f * swell * (1 - .42f * k) * ease(free, free + .14f, lerp(.58f, 1f, k)) * lerp(.55f, 1f, open)
                    if (r > .5f) for (side in if (pass == 0) intArrayOf(-1, 1) else intArrayOf(0)) {
                        frame(x, y, turn + side * 50, r, r * .38f)
                        trace(ROUND)
                    }
                }
                paint(if (pass == 0) main.deep else main.base, main.edge)
            }
        }
    }
    sprout(all[0])
}

/** Trumpets on a vine that climbs a stick. */
private fun Pen.morningGlory() {
    val pole = stalk(px(.01f, 0f), base.y, px(.01f, .93f), py(.93f), 0f, sway * 5)
    val up = ease(0f, .3f, growth)
    if (up > 0f) {
        val stick = stalk(pole.x0, pole.y0, pole.x(up), pole.y(up), 0f, sway * 5)
        draw(stick, .018f, .014f, TAN)
    }
    val top = lerp(.12f, .9f, growth)
    val n = 26
    fun vineX(t: Float) = pole.x(t) + h * .045f * sinD(t * 900 + 20)
    moveTo(vineX(0f), pole.y(0f))
    for (i in 1..n) lineTo(vineX(top * i / n), pole.y(top * i / n))
    outlinedStroke(GREEN, h * .012f, rim = h * .004f)
    val leafAt = floatArrayOf(.12f, .27f, .42f, .6f, .76f)
    for ((i, at) in leafAt.withIndex()) {
        val side = if (i % 2 == 0) -1 else 1
        leaf(GLORY_LEAF, vineX(at * top), pole.y(at * top), side * 74f, h * (.31f - .02f * i) * ease(.1f + .5f * at, .5f + .5f * at, growth), curl = side * 30f)
    }
    if (growth < .7f) sprout(stalk(vineX(0f), pole.y(0f), vineX(top), pole.y(top), 0f, 0f))
    val spots = listOf(Spot(.16f, .84f, 34f, .17f), Spot(-.18f, .62f, -38f, .16f), Spot(.2f, .4f, 44f, .15f), Spot(-.17f, .3f, -50f, .12f))
    val shown = if (rich) 4 else 3
    for (i in shown - 1 downTo 0) {
        val spot = spots[i]
        val t = (spot.y - .06f) * top
        val g = ease(.3f + .1f * i, .8f + .05f * i, growth)
        if (g == 0f) continue
        val s = stalk(vineX(t), pole.y(t), vineX(t) + h * (spot.x - .01f) * g, pole.y(t) - h * .05f * g, spot.turn * 1.6f, spot.turn)
        draw(s, .012f, .012f)
        val o = opening(i, shown)
        // the tube behind the face
        val tube = h * spot.size * .5f * ease(0f, 1f, o)
        if (tube > 1f) {
            frame(s.x3 - tube * sinD(spot.turn), s.y3 + tube * cosD(spot.turn), spot.turn, tube, tube * .5f)
            goTo(0f, -.28f); drawTo(1f, -.8f); drawTo(1f, .8f); drawTo(0f, .28f); close()
            paint(main.deep, main.edge)
        }
        flower(MORNING_GLORY, s.x3, s.y3, spot.size, spot.turn, o, key = 90 * i)
    }
}

/** A tall mast with flowers from bottom to top. */
private fun Pen.hollyhock() {
    val s = stem(0, 1, .02f, .95f, 3f)
    leavesOn(s, HOLLYHOCK_LEAF, 5, .04f, .5f, .34f, angle = 70f, curl = 30f)
    draw(s, .03f, .014f)
    sprout(s)
    val n = if (rich) 9 else 8
    for (i in n - 1 downTo 0) {
        val k = i / (n - 1f)
        val t = lerp(.36f, .985f, k)
        val side = if (i % 2 == 0) 1 else -1
        val size = lerp(.155f, .06f, k)
        val turn = s.turn(t) + side * lerp(34f, 8f, k)
        val off = side * h * size * .5f * (1 - k * .6f) * lerp(.4f * swell, 1f, swell * bloom)
        // The top never opens quite: young buds sit there.
        val open = opening(i, n) * if (i >= 6 && !rich) .45f else 1f
        flower(HOLLYHOCK, s.x(t) + off, s.y(t), size, turn, open, key = 50 * i)
    }
}

/** Velvet crests, folded like a rooster's comb. */
private fun Pen.cockscomb() {
    val all = stalks(arrayOf(Spot(.01f, .5f, 2f)), Spot(-.24f, .42f, -22f), fork = .3f)
    leavesOn(all[0], CREST_LEAF, 6, .1f, .86f, .36f, angle = 58f, curl = 26f)
    for ((i, s) in all.withIndex().reversed()) {
        val scale = if (i == 0) 1f else .42f
        draw(s, .032f * sqrt(scale), .042f * sqrt(scale), if (main === AMBER) FRESH else ROSE)
        val open = opening(i, all.size)
        bud(s.x3, s.y3, .26f * scale, s.turn(.99f), open) { crest(s.x3, s.y3, s.turn(.99f), h * swell * scale, ease(0f, 1f, open)) }
    }
    sprout(all[0])
}

private fun Pen.crest(x: Float, y: Float, turn: Float, size: Float, open: Float) {
    for (layer in 0..3) {
        val reach = size * lerp(.12f, .42f - .075f * layer, open)
        val fan = lerp(20f, 78f - 8f * layer, open)
        val folds = 6 - layer
        val steps = 72
        moveTo(x - size * .024f, y)
        for (i in 0..steps) {
            val k = i / steps.toFloat()
            val a = turn + lerp(-fan, fan, k)
            // Round folds with narrow valleys between them.
            val fold = sqrt(abs(sinD(k * 180 * folds + 90 * (layer % 2))))
            val r = reach * (1 - .2f * abs(2 * k - 1)) * (.84f + .18f * lerp(.5f, fold, open))
            lineTo(x + r * sinD(a), y - r * cosD(a))
        }
        lineTo(x + size * .024f, y)
        close()
        paint(mix(main.deep, main.base, .12f + .29f * layer), main.edge)
    }
    for (k in -3..3) {
        frame(x, y, turn + k * 17f * open, size * lerp(.1f, .15f, open) * (1 - .04f * k * k), 1f, curl = k * 5f)
        midline(.25f, 1f)
    }
    stroke(main.deep, h * .008f)
}

/** Lotus: round leaves on stalks beside a tall flower. */
private fun Pen.lotus() {
    val all = stalks(arrayOf(Spot(.03f, .58f, 2f)), Spot(.23f, .47f, 14f), fork = 0f)
    val left = stem(1, 3, -.2f, .36f, -10f)
    val right = stem(2, 3, .23f, .22f, 16f)
    for ((i, s) in listOf(left, right).withIndex()) {
        draw(s, .016f, .012f, TEAL)
        lotusPad(s.x3, s.y3, h * (if (i == 0) .19f else .165f) * ease(.1f, .9f, growth), if (i == 0) -6f else 8f)
    }
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .02f, .015f, TEAL)
        flower(LOTUS, s.x3, s.y3, if (i == 0) .36f else .15f, s.turn(.99f), opening(i, all.size), key = 40 * i)
    }
    sprout(all[0])
}

private fun Pen.lotusPad(x: Float, y: Float, r: Float, turn: Float) {
    if (r < 1f) return
    val head = Head(x, y, turn + sway * 5, 24f)
    rim(head, 0f, r, waves = 7)
    paint(TEAL.base, TEAL.edge)
    for (k in 0 until 11) {
        val a = 360f * k / 11
        val e = r * .82f * cosD(a); val u = r * .82f * sinD(a) * head.face
        moveTo(x, y); lineTo(head.toX(e, u), head.toY(e, u))
    }
    stroke(TEAL.deep, h * .006f)
    dot(x, y, h * .012f, FRESH.base)
}

/** Water lily: a wide star low above floating leaves. */
private fun Pen.waterLily() {
    val pads = floatArrayOf(-.24f, .1f, .15f, .25f, .13f, .14f, .02f, .035f, .17f)
    for (i in 0..2) {
        val r = h * pads[i * 3 + 2] * ease(.1f + .15f * i, .7f + .1f * i, growth)
        val x = lerp(base.x, px(pads[i * 3], 0f), growth); val y = base.y - h * pads[i * 3 + 1] * growth
        if (r < 1f) continue
        val notch = floatArrayOf(70f, 110f, 250f)[i]
        moveTo(x, y)
        for (k in 0..24) {
            val a = notch + 14 + 332f * k / 24
            lineTo(x + r * cosD(a), y - r * .36f * sinD(a))
        }
        close()
        paint(if (i == 2) GREEN.base else TEAL.base, TEAL.edge)
        for (k in 1..7) { val a = notch + 14 + 332f * k / 8; moveTo(x, y); lineTo(x + r * .8f * cosD(a), y - r * .29f * sinD(a)) }
        stroke(TEAL.deep, h * .005f)
    }
    val all = stalks(arrayOf(Spot(.01f, .36f, 2f)), Spot(-.22f, .3f, -14f), fork = 0f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .022f, .02f, TEAL)
        flower(WATER_LILY, s.x3, s.y3, if (i == 0) .36f else .16f, s.turn(.99f), opening(i, all.size), key = 40 * i)
    }
    sprout(all[0])
}

private fun Pen.cattail() {
    leavesAtFoot(CATTAIL_LEAF, 7, .86f, 26f, curl = 16f, width = .07f)
    val all = stalks(arrayOf(Spot(.03f, .97f, 2f), Spot(-.14f, .8f, -7f), Spot(.17f, .7f, 9f)), Spot(-.26f, .58f, -14f), fork = 0f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .015f, .008f)
        val open = opening(i, all.size)
        val size = h * swell * if (i == 0) 1f else .85f
        sheath(s, .12f, open, .6f) { free ->
            val thick = size * lerp(.35f, 1f, open)
            fun piece(from: Float, to: Float) { moveTo(s.x(from), s.y(from)); lineTo(s.x((from + to) / 2), s.y((from + to) / 2)); lineTo(s.x(to), s.y(to)) }
            piece(max(.88f, free), .995f)
            stroke(hue.accent.deep, .02f * thick)
            if (free < .87f) {
                piece(max(.65f, free), .87f)
                outlinedStroke(main, .07f * thick)
                // a soft light along the left side
                val shift = -.017f * thick
                moveTo(s.x(max(.67f, free)) + shift, s.y(max(.67f, free))); lineTo(s.x(.855f) + shift, s.y(.855f))
                stroke(mix(main.base, WHITE.base, .22f), .014f * thick)
            }
        }
    }
    sprout(all[0])
}

private fun Pen.forgetMeNot() {
    val all = stalks(arrayOf(Spot(.02f, .8f, 6f), Spot(-.22f, .6f, -30f), Spot(.23f, .58f, 32f)), Spot(-.04f, .5f, -30f), fork = .26f)
    leavesAtFoot(FORGET_LEAF, 5, .34f, 72f)
    leavesOn(all[0], FORGET_LEAF, 5, .14f, .72f, .27f, angle = 50f)
    for ((j, s) in all.withIndex().reversed()) {
        draw(s, .015f, .01f)
        val open = opening(j, all.size)
        bud(s.x3, s.y3, .12f, s.turn(.99f), open) {
            val n = if (j == 0) 10 else 7
            val size = h * swell
            for (i in n - 1 downTo 0) {
                val o = ease(0f, 1f, stage(i, n, open))
                val r = sqrt((i + .3f) / n) * .12f * size * lerp(.2f, 1f, o)
                val a = i * 137.5f + j * 50
                val color = mix(main.deep, main.base, .82f + jitter(i, .18f))
                floret(s.x3 + r * cosD(a), s.y3 - .02f * size * o + r * sinD(a) * .8f, .056f * size * o, 5, jitter(i + 40 * j, 36f), color, core.base, eye = .3f)
            }
        }
    }
    sprout(all[0])
}

/** Golden barrel cactus: a ribbed ball with golden thorns and flowers on its crown. */
private fun Pen.barrelCactus() {
    val g = lerp(.16f, 1f, growth)
    val rx = h * .355f * g; val ry = h * .33f * g
    val cx = base.x + sway * h * .01f; val cy = base.y - ry * .94f
    ellipse(cx, cy, rx, ry)
    paint(DEEP.deep, DEEP.edge)
    val ribs = 9
    val crown = cy - ry * .8f
    fun ribX(k: Int, v: Float) = cx + rx * sinD(-80f + 160f * k / (ribs - 1)) * cosD(v * 74)
    for (k in 0 until ribs - 1) {
        // the lit back of every rib
        moveTo(cx, crown)
        for (i in 0..8) { val v = -1f + i / 4f; lineTo(ribX(k, v), cy + ry * .92f * v) }
        for (i in 8 downTo 0) { val v = -1f + i / 4f; lineTo(lerp(ribX(k, v), ribX(k + 1, v), .62f), cy + ry * .92f * v) }
        close()
    }
    paint(GREEN.base)
    for (k in 0 until ribs) for (i in 0..5) {
        val v = -.82f + i * .31f
        val x = ribX(k, v); val y = cy + ry * .9f * v
        for (d in -1..1) {
            val a = d * 52f + 70f * sinD(-80f + 160f * k / (ribs - 1))
            moveTo(x, y); lineTo(x + h * .042f * g * sinD(a), y - h * .042f * g * cosD(a))
        }
    }
    stroke(AMBER.edge, h * .0075f * g)
    for (k in 0 until ribs) for (i in 0..5) {
        val v = -.82f + i * .31f
        circle(ribX(k, v), cy + ry * .9f * v, h * .009f * g)
    }
    paint(LEMON.base)
    if (growth < .7f) sprout(stalk(cx, base.y - ry * 1.7f, cx, base.y - ry * 1.94f, 0f, 0f))
    val spots = if (rich) floatArrayOf(-.14f, .16f, -.25f, .26f, .02f) else floatArrayOf(-.17f, .19f, .01f)
    for ((i, at) in spots.withIndex()) {
        val low = at * at * 1.2f
        val size = if (abs(at) < .1f) .19f else .15f
        flower(CACTUS_FLOWER, cx + h * at * g, crown + h * low * g, size, at * 130, opening(spots.size - 1 - i, spots.size), key = 50 * i)
    }
}

/** Prickly pear: flat pads that grow out of one another. */
private fun Pen.pricklyPear() {
    // parent, share along the parent, side, turn, length
    val pads = arrayOf(
        floatArrayOf(-1f, 0f, 0f, 2f, .42f), floatArrayOf(0f, .9f, -.5f, -40f, .33f), floatArrayOf(0f, .93f, .4f, 26f, .37f), floatArrayOf(1f, .95f, .1f, 8f, .22f),
    )
    fun hold(i: Int): Float {
        val (parent, s, w, turn, size) = pads[i]
        val length = h * size * if (i == 0) lerp(.22f, 1f, growth) else ease(.15f + .12f * i, .7f + .1f * i, growth)
        if (i == 0) frame(base.x, base.y + h * .01f, turn + sway * 3, length, length * .36f)
        else {
            hold(parent.toInt())
            frame(fx(s, w), fy(s, w), turn + sway * 6, length, length * .36f)
        }
        return length
    }
    for (i in pads.indices.reversed()) {
        val length = hold(i)
        if (length < 1f) continue
        trace(PAD)
        paint(TEAL.base, TEAL.edge)
        trace(PAD, half = if (pads[i][3] < -20f) -1 else 1)
        paint(mix(TEAL.base, TEAL.deep, .45f))
        for (row in 1..4) for (k in -1..1) {
            val s = row * .2f + (k and 1) * .08f; val w = k * .56f
            val x = fx(s, w); val y = fy(s, w)
            for (d in -1..1) { moveTo(x, y); lineTo(x + h * .02f * sinD(d * 40f), y - h * .02f * cosD(d * 40f)) }
        }
        stroke(CREAM.base, h * .005f)
    }
    if (growth < .7f) { hold(0); sprout(stalk(fx(.9f, 0f), fy(.9f, 0f), fx(1f, 0f), fy(1f, 0f), 0f, 0f)) }
    // pad, along, across, turn, 1 = fruit
    val tops = arrayOf(
        floatArrayOf(1f, .9f, -.62f, -52f, 1f), floatArrayOf(2f, .84f, .86f, 58f, 1f), floatArrayOf(2f, .97f, .36f, 34f, 0f),
        floatArrayOf(2f, .97f, -.42f, 4f, 1f), floatArrayOf(3f, .98f, 0f, 6f, 0f), floatArrayOf(0f, .88f, .82f, 60f, 0f),
    )
    for ((i, top) in tops.withIndex()) {
        if (i == 5 && !rich) continue
        val (pad, s, w, turn, fruit) = top
        hold(pad.toInt())
        val x = fx(s, w); val y = fy(s, w)
        if (fruit == 1f) {
            val r = h * .085f * ease(.6f, 1f, growth) * ease(.2f, 1f, bloom)
            if (r < 1f) continue
            frame(x, y, turn, r, r * .36f)
            trace(FAT)
            paint(hue.accent.base, hue.accent.edge)
        } else flower(PEAR_FLOWER, x, y, .13f, turn, opening(i, 6), key = 30 * i)
    }
}

/** Crab cactus: chains of flat links that arch over, with a flower at the ends. */
private fun Pen.crabCactus() {
    // first turn, total bend, links, link length
    val chains = arrayOf(
        floatArrayOf(-66f, 24f, 2f, .085f), floatArrayOf(46f, 54f, 3f, .1f), floatArrayOf(-12f, -120f, 5f, .13f), floatArrayOf(-6f, 124f, 5f, .2f),
    )
    val n = chains.size
    var tip = base
    for ((i, chain) in chains.withIndex()) {
        val (turn0, bend, linksF, size) = chain
        val links = linksF.toInt()
        val last = i == n - 1
        val g = if (last) lerp(.16f, 1f, growth) else stage(i, n, growth)
        if (g < .03f) continue
        var x = base.x + turn0 * h * .0003f; var y = base.y - abs(turn0) * h * .0006f * lerp(.3f, 1f, growth); var turn = turn0
        for (k in 0 until links) {
            turn = turn0 + bend * (k / (links - 1f)).let { it * it * it } * g + jitter(10 * i + k, 4f) + sway * 5
            val length = h * size * ease(.6f * k / links, .6f * k / links + .4f, g) * (1 - .06f * k)
            if (length < 1f) break
            frame(x, y, turn, length, length * .3f)
            x = fx(.96f, 0f); y = fy(.96f, 0f)
            trace(CLAW)
            paint(if (i % 2 == 0) GREEN.base else DEEP.base, DEEP.edge)
            midline(.08f, .85f)
            stroke(DEEP.deep, h * .008f)
        }
        tip = Offset(x, y)
        // The first chain is a young shoot without a flower.
        if (i == 0) continue
        val side = if (turn < 0) -1 else 1
        if (rich && i > 1) slipperFlower(x, y, side * 34f, .17f, opening(i, n))
        slipperFlower(x, y, side * floatArrayOf(122f, 164f, 162f)[i - 1], if (i == 1) .165f else .25f, opening(n - 1 - i, n))
    }
    sprout(stalk(base.x, base.y, tip.x, tip.y, 0f, 0f))
}

/** A flower of the crab cactus from the side: two tiers of petals on a pale tube, stamens hanging out of it. */
private fun Pen.slipperFlower(x: Float, y: Float, turn: Float, size: Float, open: Float) = bud(x, y, .16f, turn, open) {
    val o = ease(0f, 1f, open)
    val long = h * size * swell * lerp(.4f, 1f, o)
    fun place(at: Float) = frame(x, y, turn, long, long * .085f, curl = if (turn > 0) 14f * o else -14f * o).let { Offset(fx(at, 0f), fy(at, 0f)) }
    /** Petals around the point [at] of the tube, folded back by [back] degrees from its direction. */
    fun tier(at: Float, share: Float, back: FloatArray) {
        val foot = place(at)
        for (a in back) for (side in intArrayOf(-1, 1)) {
            frame(foot.x, foot.y, turn + side * lerp(4f, a, o), long * share, long * .095f, curl = side * 34f * o)
            trace(POINT)
            paint(mix(main.deep, main.base, if (a > 90f) .45f else 1f), main.edge, hair)
        }
    }
    for (pass in 0..1) for (k in -1..1) {
        val foot = place(.55f)
        frame(foot.x, foot.y, turn + k * 9f * o, long * .6f * lerp(.3f, 1f, o), 1f)
        if (pass == 0) midline(0f, 1f) else circle(fx(1f, 0f), fy(1f, 0f), h * .009f)
        if (k == 1) if (pass == 0) stroke(mix(main.deep, main.edge, .4f), h * .006f) else paint(core.base, core.edge, hair)
    }
    tier(.08f, .3f, floatArrayOf(118f, 72f))
    place(0f)
    trace(FAT, reach = .66f)
    paint(mix(main.base, WHITE.base, .5f), main.edge, hair)
    tier(.52f, .44f, floatArrayOf(112f, 66f, 26f))
}

/** Bird of paradise: an orange crest over a pointed beak. */
private fun Pen.birdOfParadise() {
    for ((i, turn) in floatArrayOf(-34f, 32f, -12f).withIndex()) {
        val g = ease(.1f + .1f * i, .8f + .1f * i, growth)
        leaf(PARADISE_LEAF, base.x, base.y, turn + sway * 4, h * floatArrayOf(.56f, .5f, .78f)[i] * g, curl = turn * .5f)
    }
    val all = stalks(arrayOf(Spot(.0f, .66f, 14f)), Spot(-.15f, .46f, -14f), fork = 0f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .024f, .02f, TEAL)
        val open = opening(i, all.size)
        bud(s.x3, s.y3, .2f, s.turn(.99f), open) { crane(s.x3, s.y3, if (i == 0) 1 else -1, h * swell * if (i == 0) 1f else .62f, ease(0f, 1f, open)) }
    }
    sprout(all[0])
}

/** The head of a bird of paradise, looking to the right if [side] is 1. */
private fun Pen.crane(x: Float, y: Float, side: Int, size: Float, open: Float) {
    val beak = side * lerp(14f, 80f, open)
    val reach = size * lerp(.12f, .37f, open)
    frame(x, y, beak, reach, size * .05f)
    val rootX = fx(.14f, 0f); val rootY = fy(.14f, 0f)
    for ((k, a) in floatArrayOf(-40f, 46f, -12f, 18f).withIndex()) {
        frame(rootX, rootY, lerp(beak, side * a, open), size * lerp(.1f, .37f - .02f * k, open), size * .04f, curl = side * -10f)
        trace(POINT)
        paint(if (k < 2) mix(main.deep, main.base, .4f) else main.base, main.edge)
        midline(.12f, .7f)
        stroke(main.deep, h * .005f)
    }
    frame(rootX, rootY, lerp(beak, side * 62f, open), size * .29f * open, size * .036f)
    trace(LANCE_HEAD)
    paint(hue.accent.base, hue.accent.edge)
    frame(x, y, beak, reach, side * size * .048f, curl = side * 10f)
    goTo(-.08f, .3f); curveTo(.1f, 1.1f, .5f, 1f, 1f, 0f); curveTo(.6f, -.3f, .3f, -1f, .1f, -.9f); curveTo(0f, -.8f, -.08f, -.4f, -.08f, .3f)
    close()
    paint(TEAL.base, TEAL.edge)
    goTo(.12f, -.72f); curveTo(.4f, -.6f, .7f, -.2f, .98f, 0f)
    stroke(ROSE.deep, h * .012f)
}

private val LANCE_HEAD = Shape(.1f, .4f, .5f, .4f, .56f, .45f, .54f, .7f, .48f, 1f, .46f, 1.15f, .7f, .95f, .9f, .4f, 1f, 0f)

/** Anthurium: glossy hearts, each with a yellow candle. */
private fun Pen.anthurium() {
    val all = stalks(arrayOf(Spot(.03f, .66f, 6f), Spot(-.155f, .46f, -24f)), Spot(.17f, .38f, 30f), fork = 0f)
    for ((i, turn) in floatArrayOf(-62f, 60f, 26f).withIndex())
        leaf(ANTHURIUM_LEAF, base.x, base.y, turn + sway * 4, h * floatArrayOf(.4f, .42f, .4f)[i] * ease(.1f + .1f * i, .8f, growth), curl = turn * .6f)
    for ((i, s) in all.withIndex().reversed()) {
        draw(s, .015f, .012f)
        val open = opening(i, all.size)
        bud(s.x3, s.y3, .2f, s.turn(.99f), open) {
            val o = ease(0f, 1f, open)
            val size = h * floatArrayOf(.35f, .27f, .22f)[i] * swell
            val side = if (s.x3 < base.x) -1 else 1
            // The sheet is rolled around the candle, then unrolls and leans to its side.
            val turn = s.turn(.99f) + side * 30f * o
            frame(s.x3, s.y3, turn, size * lerp(.3f, 1f, o), size * .56f * lerp(.12f, 1f, o))
            trace(HEART)
            paint(main.base, main.edge)
            trace(HEART, half = side)
            paint(mix(main.deep, main.base, .5f))
            for (k in intArrayOf(-1, 1)) { goTo(.04f, 0f); curveTo(.1f, k * .42f, .42f, k * .66f, .76f, k * .26f) }
            midline(.03f, .9f)
            stroke(main.deep, h * .006f)
            frame(s.x3, s.y3, turn - side * 14f, size * .62f * lerp(.3f, 1f, o), size * .062f, curl = side * 16f)
            trace(FAT)
            paint(core.base, core.edge)
            midline(.12f, .85f)
            stroke(core.deep, h * .008f)
        }
    }
    sprout(all[0])
}

/** Moth orchid: a row of wide flowers along an arching stalk. */
private fun Pen.orchid() {
    for ((i, turn) in floatArrayOf(-62f, 60f, -36f, 38f).withIndex()) {
        val young = ease(.05f + .08f * i, .7f + .08f * i, growth)
        leaf(ORCHID_LEAF, base.x, base.y, turn + sway * 3, h * floatArrayOf(.36f, .38f, .3f, .27f)[i] * young, curl = turn * .4f)
    }
    val s = stem(0, 1, .34f, .68f, 124f, foot = -.05f, out = -30f, arc = .74f)
    draw(s, .016f, .009f, OLIVE)
    sprout(s)
    // share along the stalk, offset to its side, size
    val places = arrayOf(
        floatArrayOf(1f, 0f, .06f), floatArrayOf(.89f, .025f, .095f), floatArrayOf(.72f, .01f, .115f),
        floatArrayOf(.54f, .045f, .13f), floatArrayOf(.37f, -.07f, .145f), floatArrayOf(.3f, .14f, .12f),
    )
    for ((i, place) in places.withIndex()) {
        if (i == 5 && !rich) continue
        val x = s.x(place[0]); val y = s.y(place[0]); val a = s.turn(place[0].coerceAtMost(.99f)) + 90f
        val off = h * place[1] * swell
        moveTo(x, y); lineTo(x + off * sinD(a), y - off * cosD(a))
        stroke(OLIVE.deep, h * .008f * swell)
        // The outermost one is still a bud.
        flower(MOTH_ORCHID, x + off * sinD(a), y - off * cosD(a), place[2], if (i % 2 == 0) 5f else -5f, opening(places.size - 1 - i, places.size) * if (i == 0) .25f else 1f, key = 40 * i)
    }
}

/** Venus flytrap: open jaws around a white flower. */
private fun Pen.flytrap() {
    val all = stalks(arrayOf(Spot(.01f, .86f, 3f), Spot(-.13f, .74f, -26f)), Spot(.15f, .7f, 28f), fork = .66f)
    for (s in all.reversed()) draw(s, .017f, .011f, FRESH)
    val turns = floatArrayOf(-65f, 65f, -36f, 38f, 3f)
    val sizes = floatArrayOf(.37f, .37f, .5f, .49f, .34f)
    for (i in turns.indices) {
        val g = ease(.05f + .06f * i, .7f + .06f * i, growth)
        trap(turns[i] + jitter(i, 4f) + sway * 3, h * sizes[i] * g, ease(0f, 1f, opening(i, turns.size)))
    }
    sprout(all[0])
    for ((i, s) in all.withIndex().reversed()) flower(TRAP_FLOWER, s.x3, s.y3, if (i == 0) .115f else .095f, s.turn(.99f), opening(i, all.size), key = 40 * i)
}

/** One leaf of the flytrap: a winged stalk and two jaws with long teeth. */
private fun Pen.trap(turn: Float, length: Float, open: Float) {
    if (length < 2f) return
    frame(base.x, base.y, turn, length * .54f, length * .1f)
    trace(ROUND)
    paint(FRESH.base, GREEN.edge)
    midline(.05f, .95f)
    stroke(GREEN.deep, h * .008f)
    val x = fx(.96f, 0f); val y = fy(.96f, 0f)
    val jaw = length * .5f
    for (side in intArrayOf(-1, 1)) {
        // A jaw is half a leaf seen from outside, with the red inner side facing the other jaw.
        frame(x, y, turn + side * lerp(5f, 36f, open), jaw, jaw * .44f, curl = side * -12f)
        for (pass in 0..1) {
            for (k in 0..5) {
                val s = .26f + k * .14f
                val rim = -side * .4f * open * sinD(180f * s)
                goTo(s, rim)
                curveTo(s + .01f, rim - side * .22f, s + .05f, rim - side * .42f, s + .15f, rim - side * lerp(.16f, .62f, open))
            }
            if (pass == 0) stroke(GREEN.edge, h * .014f) else stroke(FRESH.base, h * .006f)
        }
        trace(FAT, spread = lerp(.6f, 1f, open), half = side)
        paint(FRESH.base, GREEN.edge)
        if (open > .02f) {
            trace(PAD, spread = .46f * open, half = -side)
            trace(PAD, reach = .98f, spread = .3f * open, half = side)
            paint(main.base, main.edge)
        }
    }
}

// ---------------------------------------------------------------- the 48 plants, 12 per set

/** One row of the tables below. */
private class Plant(val name: String, val line: String, val hues: List<Hue>, val draw: Pen.() -> Unit)

/** 들꽃: flowers of fields and roadsides. */
private val WILD = listOf(
    Plant("민들레", "씨앗이 바람을 타고 멀리 날아가요.", hues(YELLOW, WHITE, LEMON)) {
        stand(DANDELION, Spot(.02f, .8f, 6f, .19f), Spot(-.2f, .56f, -20f, .15f), extra = Spot(.22f, .5f, 24f, .15f)) {
            leavesAtFoot(DANDELION_LEAF, 7, .42f, 84f, curl = 16f)
        }
    },
    Plant("코스모스", "가을 길가에서 바람 따라 한들거려요.", hues(PINK, WHITE, MAGENTA)) {
        stand(COSMOS, Spot(.03f, .78f, 8f, .2f), Spot(-.25f, .52f, -32f, .14f), extra = Spot(.26f, .48f, 34f, .13f), fork = .3f, w0 = .017f, w1 = .01f) {
            leavesOn(it, COSMOS_LEAF, 5, .08f, .62f, .4f, angle = 52f)
        }
    },
    Plant("제비꽃", "제비가 돌아올 무렵 피어나요.", listOf(Hue(PURPLE), Hue(WHITE, LILAC), Hue(LILAC))) {
        stand(VIOLET_FACE, Spot(.04f, .76f, 14f, .17f), Spot(-.18f, .58f, -18f, .15f), Spot(.22f, .46f, 26f, .14f),
            extra = Spot(-.06f, .4f, -8f, .13f), w0 = .015f, w1 = .012f) {
            leavesAtFoot(VIOLET_LEAF, 6, .44f, 74f, curl = 26f)
        }
    },
    Plant("패랭이꽃", "꽃 모양이 옛 모자 패랭이를 닮았어요.", hues(ROSE, BLUSH, WINE)) {
        stand(DIANTHUS, Spot(.02f, .82f, 6f, .165f), Spot(-.2f, .64f, -22f, .14f), Spot(.21f, .54f, 26f, .13f),
            extra = Spot(-.12f, .42f, -30f, .11f), fork = .34f, w0 = .016f, w1 = .011f, green = SAGE) {
            leavesAtFoot(PINK_LEAF, 6, .3f, 66f, curl = 10f)
            leavesOn(it, PINK_LEAF, 4, .16f, .8f, .26f, angle = 40f, pairs = true)
        }
    },
    Plant("할미꽃", "고개 숙인 꽃에 하얀 솜털이 나 있어요.", hues(WINE, PURPLE, PINK)) {
        stand(PASQUE, Spot(.15f, .74f, 150f, .27f), Spot(-.18f, .54f, -148f, .23f), extra = Spot(.24f, .42f, 150f, .16f), w0 = .022f, w1 = .015f, green = SAGE) {
            leavesAtFoot(PASQUE_LEAF, 5, .38f, 76f, curl = 16f)
        }
    },
    Plant("유채", "봄이면 제주 들판을 노랗게 물들여요.", hues(YELLOW, LEMON, AMBER)) { rapeseed() },
    Plant("토끼풀", "네 잎짜리를 찾으면 행운이 온다고 해요.", listOf(Hue(WHITE, WHITE), Hue(BLUSH, PINK), Hue(PINK, ROSE))) { clover() },
    Plant("엉겅퀴", "가시가 있어도 나비가 즐겨 찾아와요.", hues(MAGENTA, PURPLE, BLUSH)) { thistle() },
    Plant("강아지풀", "이삭이 강아지 꼬리를 꼭 닮았어요.", hues(LIME, LEMON, LILAC)) { foxtail() },
    Plant("구절초", "가을 산기슭을 하얗게 밝혀 줘요.", hues(WHITE, BLUSH, LILAC)) {
        stand(DAISY, Spot(.01f, .78f, 4f, .21f), extra = Spot(-.22f, .52f, -28f, .14f), fork = .4f, w0 = .02f, w1 = .014f) {
            leavesOn(it, DAISY_LEAF, 7, .04f, .74f, .3f, angle = 56f)
        }
    },
    Plant("개망초", "계란프라이를 닮아 계란꽃이라고도 해요.", hues(WHITE, BLUSH, LILAC)) {
        stand(
            FLEABANE, Spot(.0f, .88f, 2f, .095f), Spot(-.17f, .8f, -18f, .09f), Spot(.17f, .78f, 18f, .09f), Spot(-.29f, .64f, -30f, .085f),
            Spot(.29f, .6f, 32f, .08f), Spot(.06f, .7f, 8f, .085f), extra = Spot(-.12f, .6f, -12f, .08f), fork = .3f, w0 = .018f, w1 = .01f,
        ) { leavesOn(it, WILLOW_LEAF, 7, .05f, .6f, .3f, angle = 48f) }
    },
    Plant("억새", "가을볕을 받으면 은빛으로 물결쳐요.", hues(SILVER, PINK, LILAC)) { silverGrass() },
)

/** 숲속: the forest floor and its shrubs. */
private val FOREST = listOf(
    Plant("은방울꽃", "작은 종 같은 꽃에서 맑은 향이 나요.", hues(WHITE, BLUSH, CREAM)) { lilyOfTheValley() },
    Plant("진달래", "봄이면 꽃잎으로 화전을 부쳐 먹어요.", hues(PINK, WHITE, MAGENTA)) {
        twig(
            AZALEA, .155f, Spot(.03f, .82f, 6f), sides = listOf(-.02f to Spot(-.23f, .64f, -22f), .02f to Spot(.23f, .6f, 24f)),
            places = floatArrayOf(.72f, 1f), AZALEA_LEAF, leaves = 2, leafSize = .12f, fromSoil = true, w0 = .022f,
        )
    },
    Plant("광대버섯", "예쁘지만 독이 있으니 눈으로만 봐요.", hues(RED, AMBER, BROWN)) { mushroom() },
    Plant("고사리", "꽃 없이 홀씨로 퍼지는 오래된 식물이에요.", hues(FRESH, DEEP, AMBER)) { fern() },
    Plant("얼레지", "볕이 들면 꽃잎을 뒤로 활짝 젖혀요.", hues(MAGENTA, WHITE, LILAC)) {
        stand(DOGTOOTH, Spot(.1f, .58f, 168f, .4f), extra = Spot(-.21f, .42f, -166f, .24f), w0 = .02f, w1 = .014f, green = COPPER) {
            leavesAtFoot(FAWN_LEAF, 2, .5f, 56f, curl = 24f)
        }
    },
    Plant("금낭화", "꽃이 비단 주머니를 닮아 붙은 이름이에요.", hues(ROSE, WHITE, RED)) { bleedingHeart() },
    Plant("산딸기", "초여름 숲길에서 새콤하게 익어요.", hues(RED, AMBER, BLACKBERRY)) { raspberry() },
    Plant("복수초", "눈 속에서도 노란 꽃을 피워요.", hues(YELLOW, AMBER, LEMON)) {
        stand(ADONIS, Spot(.02f, .6f, 3f, .27f), Spot(-.21f, .36f, -22f, .165f), extra = Spot(.23f, .32f, 26f, .145f), w0 = .03f, w1 = .024f, green = OLIVE) {
            leavesAtFoot(ADONIS_LEAF, 6, .42f, 72f, curl = 12f)
        }
    },
    Plant("참나리", "잎겨드랑이의 까만 구슬눈이 싹이 돼요.", hues(ORANGE, YELLOW, CORAL)) { tigerLily() },
    Plant("동백나무", "겨울이면 동박새가 꿀을 먹으러 와요.", hues(RED, WHITE, PINK)) {
        twig(
            CAMELLIA, .165f, Spot(.05f, .84f, 10f), sides = listOf(.34f to Spot(-.23f, .62f, -34f), .5f to Spot(.235f, .56f, 44f)),
            places = floatArrayOf(.99f), CAMELLIA_LEAF, leaves = 5, leafSize = .24f,
        )
    },
    Plant("꽃무릇", "꽃이 진 뒤에야 잎이 돋아나요.", hues(RED, YELLOW, WHITE)) { spiderLily() },
    Plant("도라지", "꽃봉오리가 풍선처럼 부풀다 터져요.", hues(VIOLET, WHITE, PINK)) {
        stand(BALLOON_FLOWER, Spot(.03f, .82f, 8f, .19f), Spot(-.2f, .62f, -24f, .165f),
            extra = Spot(.22f, .52f, 28f, .14f), fork = .42f, w0 = .02f, w1 = .013f, green = TEAL) {
            leavesOn(it, BELL_LEAF, 7, .06f, .76f, .26f, angle = 60f)
        }
    },
)

/** 앞뜰: what people plant in front of the house. */
private val YARD = listOf(
    Plant("튤립", "해가 지면 꽃잎을 살며시 오므려요.", hues(CORAL, YELLOW, PURPLE)) {
        stand(TULIP, Spot(.01f, .6f, 2f, .38f), extra = Spot(-.22f, .4f, -14f, .25f), w0 = .03f, w1 = .024f, green = TEAL) {
            leavesAtFoot(TULIP_LEAF, 3, .62f, 30f, curl = 22f)
        }
    },
    Plant("해바라기", "어린 꽃봉오리는 해를 따라 움직여요.", hues(YELLOW, AMBER, LEMON, core = BROWN)) {
        stand(SUNFLOWER, Spot(.01f, .7f, 4f, .25f), extra = Spot(-.225f, .42f, -34f, .14f), fork = .36f, w0 = .034f, w1 = .024f) {
            leavesOn(it, SUN_LEAF, 5, .1f, .72f, .4f, angle = 64f, curl = 34f)
        }
    },
    Plant("장미", "오래전부터 향수의 재료로 쓰였어요.", hues(RED, BLUSH, APRICOT)) {
        stand(ROSE_BLOOM, Spot(.02f, .68f, 4f, .25f), extra = Spot(-.23f, .5f, -24f, .15f), fork = .4f, w0 = .024f, w1 = .018f, green = DEEP) {
            leavesOn(it, ROSE_LEAF, 5, .12f, .74f, .46f, angle = 58f)
        }
    },
    Plant("수국", "흙의 성질에 따라 꽃색이 달라져요.", hues(BLUE, PINK, LILAC)) { hydrangea() },
    Plant("작약", "꽃이 탐스럽고 커서 함박꽃이라고도 해요.", hues(PINK, WHITE, WINE)) {
        stand(PEONY, Spot(.0f, .66f, 3f, .29f), extra = Spot(-.25f, .46f, -30f, .14f), fork = .36f, w0 = .026f, w1 = .02f) {
            leavesOn(it, PEONY_LEAF, 5, .08f, .74f, .52f, angle = 60f)
        }
    },
    Plant("라벤더", "마른 뒤에도 향기가 오래 남아요.", hues(PURPLE, LILAC, BLUE)) { lavender() },
    Plant("나팔꽃", "이른 아침에 피고 한낮이면 오므라들어요.", hues(BLUE, ROSE, PURPLE)) { morningGlory() },
    Plant(
        "수선화", "이른 봄 노란 나팔 모양 꽃을 내밀어요.",
        listOf(Hue(LEMON, YELLOW, AMBER), Hue(WHITE, YELLOW, ORANGE), Hue(CREAM, APRICOT, CORAL)),
    ) {
        stand(DAFFODIL, Spot(.1f, .74f, 38f, .21f), Spot(-.16f, .56f, -36f, .17f), extra = Spot(.24f, .46f, 44f, .15f), w0 = .022f, w1 = .016f, green = TEAL) {
            leavesAtFoot(STRAP_LEAF, 6, .6f, 34f, curl = 20f)
        }
    },
    Plant("접시꽃", "아래에서 위로 차례차례 꽃이 피어요.", hues(ROSE, BLUSH, WINE, core = CREAM)) { hollyhock() },
    Plant("맨드라미", "닭 볏을 닮아 계관화라고도 불러요.", hues(WINE, AMBER, MAGENTA)) { cockscomb() },
    Plant("매화나무", "추위가 다 가시기 전에 꽃을 피워요.", hues(WHITE, PINK, RED)) {
        twig(
            PLUM, .1f, Spot(.1f, .9f, -14f), sides = listOf(.32f to Spot(-.29f, .66f, -14f), .52f to Spot(.31f, .7f, 16f)),
            places = floatArrayOf(.5f, .76f, 1f), bark = COCOA, w0 = .05f,
        )
    },
    Plant("꽃양귀비", "종이처럼 얇은 꽃잎이 바람에 팔랑여요.", hues(RED, ORANGE, BLUSH, accent = INK)) {
        stand(POPPY, Spot(.04f, .74f, 8f, .23f), Spot(-.22f, .5f, -22f, .16f), extra = Spot(.25f, .44f, 28f, .14f), w0 = .016f, w1 = .012f) {
            leavesAtFoot(POPPY_LEAF, 7, .4f, 66f, curl = 20f)
        }
    },
)

/** 연못과 온실: by the pond and under glass. */
private val POND_AND_GLASS = listOf(
    Plant("연꽃", "잎에 떨어진 물방울이 또르르 굴러가요.", hues(PINK, WHITE, LEMON)) { lotus() },
    Plant("수련", "밤이면 꽃잎을 접고 잠을 자요.", hues(WHITE, ROSE, LILAC)) { waterLily() },
    Plant("붓꽃", "꽃봉오리가 먹을 머금은 붓을 닮았어요.", hues(VIOLET, SKY, YELLOW, accent = LEMON)) {
        stand(IRIS, Spot(.02f, .66f, 3f, .33f), extra = Spot(-.21f, .46f, -14f, .2f), w0 = .022f, w1 = .018f, green = TEAL) {
            leavesAtFoot(IRIS_LEAF, 6, .66f, 28f, curl = 10f, width = .06f)
        }
    },
    Plant("부들", "소시지 같은 이삭 속에 솜털이 가득해요.", hues(BROWN, CHESTNUT, COCOA, accent = TAN)) { cattail() },
    Plant("물망초", "'나를 잊지 말아요'라는 꽃말이 있어요.", hues(SKY, PINK, WHITE)) { forgetMeNot() },
    Plant("금호선인장", "금빛 가시로 뜨거운 볕을 가려요.", hues(YELLOW, MAGENTA, ORANGE)) { barrelCactus() },
    Plant("백년초", "납작한 줄기 끝에 붉은 열매가 맺혀요.", hues(YELLOW, ORANGE, PINK, accent = WINE)) { pricklyPear() },
    Plant("게발선인장", "마디진 줄기가 게의 발을 닮았어요.", hues(ROSE, WHITE, CORAL)) { crabCactus() },
    Plant("극락조화", "꽃이 극락조의 머리를 닮았어요.", hues(ORANGE, YELLOW, WHITE, accent = VIOLET)) { birdOfParadise() },
    Plant("안스리움", "하트 모양은 꽃이 아니라 변형된 잎이에요.", hues(RED, WHITE, PINK, core = LEMON)) { anthurium() },
    Plant("호접란", "나비가 줄지어 앉은 모습을 닮았어요.", listOf(Hue(BLUSH, MAGENTA), Hue(WHITE, YELLOW), Hue(MAGENTA, WINE))) { orchid() },
    Plant("파리지옥", "1초도 안 되는 사이에 잎을 닫아요.", hues(CORAL, AMBER, WINE)) { flytrap() },
)

private val plants: List<Plant> = WILD + FOREST + YARD + POND_AND_GLASS
