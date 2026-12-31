package dev.mseok.harugarden.workout

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import dev.mseok.harugarden.workout.Part.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * A small 3D mannequin, measured in centimetres and drawn flat.
 *
 * Space: x points where the person faces when standing, y is up from the floor, z points to the viewer.
 * Angles: degrees in the x-y plane, 0 = forward, 90 = up. Someone lying face down is a standing person turned by -90,
 * someone lying on their back is turned by +90, so knees and elbows bend the right way in every position.
 *
 * sceneOf() is the table: for each move where the camera is, which parts work, which props there are, and how the pose
 * follows the phase. Everything below it only knows how to draw a pose.
 */

/**
 * Draws the movement filling this DrawScope's size (the largest centred 4:3 area). [phase] 0 is the starting position
 * and 1 the other end of the movement. [ink] = body, [soft] = far-side limbs, floor and props, [accent] = the limbs or
 * muscles doing the work.
 */
fun DrawScope.drawMove(move: Move, phase: Float, ink: Color, soft: Color, accent: Color) {
    val scene = SCENES.getValue(move)
    val camera = scene.camera
    val body = Skeleton(scene.pose(phase.coerceIn(0f, 1f)))
    val width = min(size.width, size.height * 4f / 3f)
    val height = width * 3f / 4f
    val scale = width / camera.width
    withTransform({
        translate(size.width / 2f, (size.height + height) / 2f - height * camera.floor)
        scale(scale, scale, Offset.Zero)
        translate(-camera.centre, 0f)
    }) {
        val stage = Stage(this, camera, ink, soft, accent)
        inOwnLayer(camera.frame) { scene.behind(stage, body) }
        inOwnLayer(camera.frame) { stage.mannequin(scene, body) }
        scene.cue(stage, body)
    }
}

/** Shapes cut a thin gap into whatever they overlap. A layer keeps that cut away from the app's background. */
private inline fun DrawScope.inOwnLayer(bounds: Rect, draw: () -> Unit) {
    drawContext.canvas.saveLayer(bounds, Paint())
    draw()
    drawContext.canvas.restore()
}

// Space ---------------------------------------------------------------------------------------------------------------

internal class P(val x: Float, val y: Float, val z: Float = 0f) {
    operator fun plus(o: P) = P(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: P) = P(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = P(x * k, y * k, z * k)
    infix fun dot(o: P) = x * o.x + y * o.y + z * o.z
    val length get() = sqrt(this dot this)
    fun unit() = this * (1f / length.coerceAtLeast(1e-4f))
    fun mirrored(side: Float) = P(x, y, z * side)
}

private const val DEGREE = PI.toFloat() / 180f

private fun aim(degrees: Float) = P(cos(degrees * DEGREE), sin(degrees * DEGREE))

/** [local] is given for a foot pointing forward; turn it so the foot points along [tip]. */
internal fun turn(local: P, tip: P) = P(local.x * tip.x - local.y * tip.y, local.x * tip.y + local.y * tip.x, local.x * tip.z)

private fun mix(from: Float, to: Float, t: Float) = from + (to - from) * t
private fun mix(from: P, to: P, t: Float) = from + (to - from) * t
private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** Angle at which a rod of [length] must leave [pivot] so that its end is [reach] away from [target]. */
private fun rodAngle(pivot: P, length: Float, target: P, reach: Float): Float {
    val x = target.x - pivot.x
    val y = target.y - pivot.y
    val distance = hypot(x, y)
    val corner = (length * length + distance * distance - reach * reach) / (2f * length * distance)
    return (atan2(y, x) + acos(corner.coerceIn(-1f, 1f))) / DEGREE
}

/** Width of the cut that separates a limb from whatever is behind it. */
private const val GAP = 1.7f

// Body ----------------------------------------------------------------------------------------------------------------

private const val TORSO = 48f
private const val NECK = 27f
private const val HEAD = 12f
private const val UPPER_ARM = 28f
private const val FOREARM = 25f
private const val THIGH = 42f
private const val SHIN = 41f
private const val LEG = THIGH + SHIN
private const val SHOULDER_Z = 18f
private const val HIP_Z = 8.5f

/** Shoulder to wrist with the elbow straight but not locked. */
private const val STRAIGHT_ARM = 52.9f

/** Heights of the ankle above the sole and of the wrist above whatever the palm presses on. */
private const val ANKLE = 7.4f
private const val PALM = 4.2f
private val HEEL_AT = P(-2.2f, -3.2f)
internal val TOE_AT = P(14.5f, -4.2f)
internal const val TOE_RADIUS = 3.2f

/** The hips are about one gap wider than the thigh, so a thigh sits in them like in a socket. */
private const val THIGH_RADIUS = 9f
private const val HIP_RADIUS = THIGH_RADIUS + GAP - 0.4f
private const val RIB_RADIUS = 12.5f

/** An arm or a leg. [tip] is where the hand or foot points; without it hands follow the forearm and feet stay square. */
internal sealed interface Limb { val tip: P? }

/** Both bones given as angles; [out] lifts the whole limb sideways, away from the body. */
internal class Swing(val upper: Float, val lower: Float, override val tip: P? = null, val out: Float = 0f) : Limb

/** The wrist or ankle is at [at] (z counts outward from the body's middle) and the joint between bends towards [pole]. */
internal class Hold(val at: P, override val tip: P? = null, val pole: P? = null) : Limb

internal class Pose(
    val pelvis: P,
    val torso: Float,
    val nearArm: Limb,
    val nearLeg: Limb,
    val farArm: Limb = nearArm,
    val farLeg: Limb = nearLeg,
    val head: Float = torso,
    /** How far the shoulders sit above their normal place, towards the ears. */
    val shrug: Float = 0f,
    /** 0 = breathed out, 1 = ribcage full. */
    val breath: Float = 0f,
    /** 1 = shoulder blades pulled together. */
    val squeeze: Float = 0f,
)

internal class Bones(val root: P, val joint: P, val end: P, val tip: P)

internal class Skeleton(val pose: Pose) {
    val up = aim(pose.torso)
    val front = P(up.y, -up.x)
    val pelvis = pose.pelvis
    val chest = pelvis + up * TORSO
    val head = chest + aim(pose.head) * NECK
    val face = aim(pose.head - 90f)
    val nearArm = arm(pose.nearArm, 1f)
    val farArm = arm(pose.farArm, -1f)
    val nearLeg = leg(pose.nearLeg, 1f)
    val farLeg = leg(pose.farLeg, -1f)

    private fun arm(limb: Limb, side: Float) =
        solve(limb, chest + up * pose.shrug + P(0f, 0f, SHOULDER_Z * side), UPPER_ARM, FOREARM, side, bend = -1f)

    private fun leg(limb: Limb, side: Float) =
        solve(limb, pelvis + P(0f, 0f, HIP_Z * side), THIGH, SHIN, side, bend = 1f)

    /** [bend] is +1 for knees, which fold forward, and -1 for elbows, which fold back. */
    private fun solve(limb: Limb, root: P, a: Float, b: Float, side: Float, bend: Float): Bones {
        val joint: P
        val end: P
        when (limb) {
            is Swing -> {
                val sideways = P(0f, 0f, sin(limb.out * DEGREE) * side)
                val inPlane = cos(limb.out * DEGREE)
                joint = root + (aim(limb.upper) * inPlane + sideways) * a
                end = joint + (aim(limb.lower) * inPlane + sideways) * b
            }
            is Hold -> {
                val way = limb.at.mirrored(side) - root
                val reach = way.length.coerceIn(abs(a - b) + 0.1f, a + b - 0.01f)
                val along = way.unit()
                val pole = limb.pole?.mirrored(side) ?: P(-along.y * bend, along.x * bend)
                val out = (pole - along * (pole dot along)).unit()
                val near = (a * a - b * b + reach * reach) / (2f * reach)
                joint = root + along * near + out * sqrt(max(0f, a * a - near * near))
                end = root + along * reach
            }
        }
        val lower = (end - joint).unit()
        val tip = limb.tip?.mirrored(side) ?: if (bend > 0f) P(-lower.y, lower.x) else lower
        return Bones(root, joint, end, tip)
    }
}

// Poses shared by several moves ---------------------------------------------------------------------------------------

private val FLAT = aim(0f)
private val TURNED_OUT = P(0.85f, 0f, 0.5f)

/** Pelvis position when the ankle stands at [ankle]. */
private fun above(ankle: P, thigh: Float, shin: Float) = ankle - aim(shin) * SHIN - aim(thigh) * THIGH

/** Ankle position when the toes stay on [surface] at [x] and the foot points along [tip]. */
private fun onToes(x: Float, tip: P, surface: Float = 0f) = P(x, surface + TOE_RADIUS) - turn(TOE_AT, tip)

private fun hand(x: Float, surface: Float, z: Float = 22f, pole: P? = null) = Hold(P(x, surface + PALM, z), FLAT, pole)

private fun foot(x: Float, z: Float = HIP_Z, tip: P = FLAT) = Hold(P(x, ANKLE, z), tip)

private fun standing(arms: Limb, shrug: Float = 0f, breath: Float = 0f) =
    Pose(P(0f, ANKLE + LEG - 0.1f), 90f, arms, foot(0f, 10.5f, tip = TURNED_OUT), shrug = shrug, breath = breath)

/**
 * One stiff line from heel to head that tips around the planted feet. At t = 0 the arms are straight, at t = 1 the line
 * has sunk to [lowest] degrees.
 */
private fun pushup(t: Float, hands: Hold, lowest: Float, heelsDown: Boolean = false): Pose {
    val pivot = if (heelsDown) P(0f, ANKLE) else P(0f, TOE_RADIUS)
    val rod = if (heelsDown) P(LEG + TORSO, 0f) else P(LEG + TORSO - TOE_AT.y, TOE_AT.x)
    val reach = sqrt(STRAIGHT_ARM * STRAIGHT_ARM - (hands.at.z - SHOULDER_Z).let { it * it })
    val highest = rodAngle(pivot, rod.length, hands.at, reach) - atan2(rod.y, rod.x) / DEGREE
    val line = mix(highest, lowest, t)
    val foot = if (heelsDown) FLAT else aim(line - 90f)
    val ankle = if (heelsDown) pivot else onToes(0f, foot)
    return Pose(ankle + aim(line) * LEG, line, hands, Swing(line + 180f, line + 180f, foot))
}

private fun squat(thigh: Float, shin: Float, torso: Float, arms: Limb, head: Float = mix(torso, 90f, 0.5f)) =
    Pose(above(P(0f, ANKLE), thigh, shin), torso, arms, Swing(thigh, shin, FLAT), head = head)

/** Hands and knees on straight arms; [thigh] is the angle from the planted knee up to the hip. */
private fun allFours(thigh: Float, arm: Limb = ON_HANDS, leg: Limb = Swing(thigh - 180f, -178f, TOES_BACK)): Pose {
    val pelvis = P(0f, 6.8f) + aim(thigh) * THIGH
    val torso = rodAngle(pivot = pelvis, TORSO, ON_HANDS.at, STRAIGHT_ARM)
    return Pose(pelvis, torso, arm, Swing(thigh - 180f, -180f, TOES_BACK), ON_HANDS, leg, head = torso - 6f)
}

private val TOES_BACK = aim(-165f)
private val ON_HANDS = hand(47f, 0f, 18f)

/** Lying on the back with the shoulders planted at x = 0 and the hips lifted by turning the torso. */
private fun bridge(torso: Float, heel: P, toes: Float) =
    Pose(P(0f, 12.5f) - aim(torso) * TORSO, torso, ARMS_ON_FLOOR, Hold(heel, aim(toes)), head = 180f)

private val ARMS_ON_FLOOR = hand(51.5f, 0f, 23f, pole = P(0f, 0.2f, 1f))
private val ON_BACK = P(TORSO, 12.5f)
private val TABLETOP = Swing(92f, 0f, aim(85f))

private const val BAR = 200f

/** Hanging from the bar at x = 0. [pull] 0 = straight arms, 1 = chin over the bar. */
private fun hang(pull: Float, legs: Limb = HANGING_LEGS, shrug: Float = mix(5f, 0f, pull), squeeze: Float = 0f): Pose {
    val torso = mix(91f, 98f, pull)
    val shoulder = P(mix(-3f, -14f, ease(1.6f * pull)), mix(BAR - 53f, BAR - 9f, pull))
    val grip = Hold(P(0f, BAR - 1f, 28f), aim(90f), pole = P(0.35f, -1f, 0.25f))
    val pelvis = shoulder - aim(torso) * (TORSO + shrug)
    return Pose(pelvis, torso, grip, legs, head = mix(91f, 94f, pull), shrug = shrug, squeeze = squeeze)
}

private val HANGING_LEGS = Swing(-80f, -140f, aim(-52f))
private val HANDS_ON_HIPS = Swing(-124f, -43f)

private fun balancing(t: Float) = Swing(mix(-95f, -8f, t), mix(-84f, 3f, t))

private fun walkingArm(stride: Float) = Swing(-94f + 24f * stride, -78f + 32f * stride)

private fun walkingLeg(stride: Float): Limb {
    val front = max(0f, stride).let { it * it }
    val back = max(0f, -stride).let { it * it }
    return Hold(P(27f * stride, ANKLE + front + 7f * back, HIP_Z), aim(14f * front - 30f * back))
}

// The table -----------------------------------------------------------------------------------------------------------

/**
 * [yaw] turns the person towards the viewer: 0 = side view, 90 = front view, -90 = from behind. [pitch] lifts the camera:
 * 90 = from above. [centre] and [width] frame the picture in centimetres; the floor sits at [floor] of the height.
 */
internal class Camera(val yaw: Float, val centre: Float, val width: Float, val floor: Float = 0.06f, val pitch: Float = 0f) {
    /** True when both sides of the body are equally close, so neither is the far side. */
    val evenSides = abs(yaw) > 58f || pitch > 45f
    /** True when the picture shows the person's back. */
    val showsBack = yaw < -58f || pitch > 45f
    val frame = Rect(centre - width / 2f, width * 0.75f * (floor - 1f), centre + width / 2f, width * 0.75f * floor)
}

internal enum class Part { NEAR_ARM, FAR_ARM, NEAR_THIGH, NEAR_SHIN, FAR_THIGH, FAR_SHIN, CORE, CHEST, BACK, LATS, GLUTE }

internal class Scene(
    val camera: Camera,
    val work: Set<Part>,
    /** Drawn before the person. */
    val behind: Stage.(Skeleton) -> Unit = { floor() },
    /** Drawn after the torso but before the arms. */
    val held: Stage.(Skeleton) -> Unit = {},
    /** Arrows and marks, drawn last. */
    val cue: Stage.(Skeleton) -> Unit = {},
    val pose: (Float) -> Pose,
)

internal val SCENES: Map<Move, Scene> = Move.entries.associateWith(::sceneOf)

private fun sceneOf(move: Move): Scene = when (move) {
    // Warm-up
    Move.MARCH -> Scene(Camera(22f, 4f, 266f), setOf(NEAR_THIGH, NEAR_SHIN, FAR_THIGH, FAR_SHIN)) { t ->
        val swing = mix(-1f, 1f, ease(t))
        fun lifted(k: Float) = Swing(mix(-90f, -4f, k), mix(-90f, -98f, k), aim(mix(0f, -8f, k)))
        fun arm(k: Float) = Swing(-92f + 34f * k, -40f + 44f * k)
        Pose(P(0f, ANKLE + LEG), 90f, arm(swing), lifted(ease(1f - 2f * t)), arm(-swing), lifted(ease(2f * t - 1f)))
    }
    Move.SHOULDER_CIRCLE -> Scene(Camera(90f, 0f, 266f), setOf(NEAR_ARM, FAR_ARM), cue = { shoulderLoops() }) { t ->
        val elbow = aim(mix(-52f, 60f, t))
        val shoulder = ANKLE + LEG + TORSO + 4f * t
        val wrist = P(7f, shoulder + mix(3f, 9f, t), 22f)
        val onShoulder = Hold(wrist, P(-0.5f, mix(0.4f, -0.3f, t), -0.8f), pole = P(0.1f, elbow.y, elbow.x))
        standing(onShoulder, shrug = 4f * t)
    }
    Move.SKY_REACH_SQUAT -> Scene(Camera(38f, 2f, 292f), setOf(NEAR_ARM, FAR_ARM, NEAR_THIGH)) { t ->
        val arms = Swing(mix(84f, -74f, t), mix(87f, -40f, t), out = mix(13f, 2f, t))
        squat(mix(-89f, -32f, t), mix(-91f, -110f, t), mix(90f, 66f, t), arms)
    }
    Move.WRIST_PREP -> Scene(Camera(18f, 20f, 188f, 0.2f), setOf(NEAR_ARM, FAR_ARM), cue = { rockingArrow() }) { t ->
        allFours(mix(105f, 72f, t))
    }

    // Push
    Move.WALL_PUSHUP -> Scene(Camera(-16f, 40f, 262f), setOf(NEAR_ARM, CHEST), { wall(86f); floor() }) { t ->
        pushup(t, Hold(P(81.8f, 111f, 22f), aim(90f)), lowest = 64f, heelsDown = true)
    }
    Move.DESK_PUSHUP -> Scene(Camera(18f, 60f, 232f), setOf(NEAR_ARM, CHEST), { desk(83f); floor() }) { t ->
        pushup(t, hand(89f, 74f), lowest = 40f)
    }
    Move.CHAIR_PUSHUP -> Scene(
        Camera(-5f, 82f, 212f), setOf(NEAR_ARM, CHEST), { wall(165f); chair(106f, 162f, back = 0); floor() },
    ) { t -> pushup(t, hand(110f, SEAT, 18f), lowest = 23f) }
    Move.PUSHUP -> Scene(Camera(18f, 74f, 205f, 0.26f), setOf(NEAR_ARM, CHEST)) { t ->
        pushup(t, hand(121f, 0f), lowest = 0f)
    }
    Move.DIAMOND_PUSHUP -> Scene(
        Camera(28f, 68f, 198f, 0.2f), setOf(NEAR_ARM, FAR_ARM), cue = { diamondHands(Offset(14f, -93f)) },
    ) { t -> pushup(t, hand(114f, 0f, 5f), lowest = 1f) }

    // Pull without a bar
    Move.PRONE_W -> Scene(
        Camera(0f, 6f, 246f, 0.44f, pitch = 60f), setOf(NEAR_ARM, FAR_ARM, BACK), { mat(-108f, 120f, 64f) },
    ) { t ->
        val wrist = mix(P(100.6f, 8f, 25f), P(50f, 16f, 46f), t)
        val arm = Hold(wrist, mix(FLAT, P(0.9f, 0f, 0.4f), t), pole = P(-1f, 0.3f, 0.5f))
        Pose(P(0f, 11.5f), mix(2f, 7f, t), arm, Swing(-180f, -180f, aim(-170f)), head = 2f, squeeze = t)
    }
    Move.BACKPACK_ROW -> Scene(Camera(20f, 10f, 224f), setOf(NEAR_ARM, BACK), held = { backpack(it) }) { t ->
        val grip = Hold(mix(P(29f, 53f, 9f), P(13f, 78f, 9f), t), aim(-90f))
        Pose(above(P(0f, ANKLE), -62f, -99f), 24f, grip, Swing(-62f, -99f, FLAT), head = 32f)
    }
    Move.ONE_ARM_BACKPACK_ROW -> Scene(
        Camera(18f, 24f, 222f), setOf(NEAR_ARM, BACK), { chair(50f, 90f, back = 1); floor() }, { backpack(it) },
    ) { t ->
        val row = Hold(mix(P(43f, 46f, 19f), P(12f, 82f, 19f), t), aim(-90f))
        Pose(P(0f, 83.5f), 18f, row, foot(-29f), hand(57f, SEAT, 16f), foot(16f), head = 23f)
    }

    // Pull on a bar
    Move.SCAP_PULL -> Scene(
        Camera(-80f, 0f, 326f, 0.04f), setOf(BACK), { posts(); floor(); bar() }, cue = { shouldersDownArrows() },
    ) { t -> hang(0f, shrug = mix(10f, -4f, t), squeeze = t) }
    Move.ASSISTED_PULLUP -> Scene(
        Camera(64f, 0f, 326f, 0.04f), setOf(NEAR_ARM, FAR_ARM, LATS),
        { posts(); chair(-34f, 6f, back = -1); floor() }, { bar() },
    ) { t ->
        val tip = aim(-60f * ease(1.6f * t - 0.6f))
        hang(t, Hold(onToes(3f, tip, SEAT) + P(0f, 0f, HIP_Z), tip))
    }
    Move.NEGATIVE_PULLUP -> Scene(
        Camera(70f, 0f, 326f, 0.04f), setOf(NEAR_ARM, FAR_ARM, LATS),
        { posts(); chair(-24f, 16f, back = -1, z = -37f); floor() }, { bar() }, { slowDownArrow() },
    ) { t -> hang(1f - t) }
    Move.PULLUP -> Scene(
        Camera(70f, 0f, 326f, 0.04f), setOf(NEAR_ARM, FAR_ARM, LATS), { posts(); floor() }, { bar() },
    ) { t -> hang(t) }

    // Squat
    Move.CHAIR_SQUAT -> Scene(
        Camera(24f, -6f, 266f), setOf(NEAR_THIGH, GLUTE), { chair(-62f, -20f, back = -1); floor() },
    ) { t -> squat(mix(-89f, -6f, t), mix(-91f, -105f, t), mix(90f, 58f, t), balancing(t)) }
    Move.SQUAT -> Scene(Camera(24f, 4f, 266f), setOf(NEAR_THIGH, GLUTE)) { t ->
        squat(mix(-89f, -1f, t), mix(-91f, -114f, t), mix(90f, 57f, t), balancing(t))
    }
    Move.SPLIT_SQUAT -> Scene(Camera(14f, -4f, 256f), setOf(NEAR_THIGH, GLUTE)) { t ->
        val rear = aim(mix(-48f, -72f, t))
        val rearLeg = Hold(onToes(-46f, rear) + P(0f, 0f, HIP_Z), rear)
        Pose(P(-4f, mix(80f, 49.5f, t)), 88f, HANDS_ON_HIPS, foot(34f), farLeg = rearLeg)
    }
    Move.BULGARIAN_SQUAT -> Scene(
        Camera(14f, -20f, 262f), setOf(NEAR_THIGH, GLUTE), { chair(-92f, -48f, back = -1); floor() },
    ) { t ->
        val rearLeg = Hold(P(-58f, SEAT + 5f, HIP_Z), aim(-172f))
        Pose(P(mix(-4f, -9f, t), mix(84f, 51f, t)), mix(86f, 78f, t), HANDS_ON_HIPS, foot(26f), farLeg = rearLeg)
    }
    Move.SHRIMP_SQUAT -> Scene(Camera(14f, 0f, 266f), setOf(NEAR_THIGH, GLUTE)) { t ->
        val thigh = mix(-89f, 5f, t)
        val shin = mix(-91f, -124f, t)
        val rearLeg = Swing(mix(-96f, -137f, t), mix(-186f, -246f, t), aim(mix(-110f, -170f, t)))
        Pose(
            above(P(0f, ANKLE), thigh, shin), mix(89f, 52f, t), balancing(t), Swing(thigh, shin, FLAT),
            farLeg = rearLeg, head = mix(89f, 70f, t),
        )
    }

    // Hips and hamstrings
    Move.BRIDGE -> Scene(Camera(14f, 34f, 186f, 0.26f), setOf(NEAR_THIGH, GLUTE)) { t ->
        bridge(mix(181f, 203f, t), P(82f, ANKLE, 10f), 0f)
    }
    Move.RDL -> Scene(Camera(20f, 8f, 266f), setOf(NEAR_THIGH, GLUTE)) { t ->
        val arms = Swing(mix(-86f, -93f, t), mix(-78f, -88f, t))
        squat(mix(-89f, -64f, t), mix(-91f, -94f, t), mix(90f, 17f, t), arms, head = mix(90f, 26f, t))
    }
    Move.SINGLE_LEG_RDL -> Scene(Camera(14f, -10f, 266f), setOf(NEAR_THIGH, GLUTE)) { t ->
        val thigh = mix(-89f, -72f, t)
        val shin = mix(-91f, -95f, t)
        val rearLeg = Swing(mix(-95f, -175f, t), mix(-110f, -177f, t), aim(mix(-8f, -88f, t)))
        Pose(
            above(P(0f, ANKLE), thigh, shin), mix(90f, 7f, t), Swing(mix(-95f, -92f, t), mix(-84f, -88f, t)),
            Swing(thigh, shin, FLAT), farLeg = rearLeg, head = mix(90f, 14f, t),
        )
    }
    Move.SLIDE_NEGATIVE -> slide(hipsOut = 181f, heelOut = 130f) { slideArrow(both = false) }
    Move.SLIDE_CURL -> slide(hipsOut = 194f, heelOut = 127.8f) { slideArrow(both = true) }

    // Core
    Move.HEEL_TAP -> Scene(Camera(14f, 42f, 200f, 0.24f), setOf(NEAR_THIGH, NEAR_SHIN)) { t ->
        val leg = Swing(mix(92f, 40f, t), mix(0f, -50f, t), aim(mix(85f, 20f, t)))
        Pose(ON_BACK, 180f, ARMS_ON_FLOOR, leg, farLeg = TABLETOP)
    }
    Move.DEAD_BUG -> Scene(Camera(14f, 42f, 235f, 0.26f), setOf(NEAR_ARM, FAR_THIGH, FAR_SHIN)) { t ->
        val arm = Swing(mix(90f, 170f, t), mix(88f, 174f, t))
        val leg = Swing(mix(92f, 9f, t), mix(0f, 5f, t), aim(mix(85f, 70f, t)))
        Pose(ON_BACK, 180f, arm, TABLETOP, Swing(90f, 88f), leg)
    }
    Move.BIRD_DOG -> Scene(Camera(14f, 4f, 235f, 0.24f), setOf(NEAR_ARM, FAR_THIGH, FAR_SHIN)) { t ->
        val shoulder = Skeleton(allFours(90f)).nearArm.root
        val planted = ON_HANDS.at - shoulder
        val lift = mix(atan2(planted.y, planted.x) / DEGREE, 9f, t)
        val arm = Hold(shoulder + aim(lift) * STRAIGHT_ARM, aim(mix(0f, 9f, t)))
        allFours(90f, arm, Swing(mix(-90f, -182f, t), mix(-178f, -180f, t), aim(mix(-165f, -90f, t))))
    }
    Move.PLANK -> Scene(Camera(14f, 80f, 212f, 0.28f), setOf(CORE), cue = { breeze(it) }) { t ->
        val line = pushup(1f, ON_HANDS, lowest = 6.6f)
        Pose(line.pelvis, line.torso, Swing(-90f, 0f), line.nearLeg, breath = t)
    }
    Move.SHOULDER_TAP -> Scene(Camera(59f, 36f, 158f, 0.13f), setOf(FAR_ARM)) { t ->
        val planted = hand(123f, 0f, 21f)
        val line = pushup(0f, planted, lowest = 0f)
        val tap = Hold(mix(planted.at, P(131f, 49f, -16f), t), mix(FLAT, P(0f, 0.5f, -0.85f), t), P(-0.4f, -1f, 0.8f))
        Pose(line.pelvis, line.torso, planted, line.nearLeg, tap)
    }

    // Cool-down
    Move.SLOW_WALK -> Scene(Camera(20f, 0f, 262f), setOf(NEAR_THIGH, NEAR_SHIN, FAR_THIGH, FAR_SHIN)) { t ->
        val stride = cos(PI.toFloat() * t)
        val hips = P(0f, 89.8f - 5.3f * stride * stride)
        Pose(hips, 89f, walkingArm(-stride), walkingLeg(stride), walkingArm(stride), walkingLeg(-stride))
    }
    Move.CHEST_STRETCH -> Scene(Camera(16f, -6f, 266f), setOf(CHEST, NEAR_ARM)) { t ->
        val torso = mix(90f, 95f, t)
        val pelvis = P(0f, ANKLE + LEG)
        val clasped = pelvis + aim(torso) * TORSO + aim(mix(-110f, -141f, t)) * 50.9f + P(0f, 0f, 4f)
        Pose(pelvis, torso, Hold(clasped), Swing(-90f, -90f, FLAT), head = mix(88f, 104f, t))
    }
    Move.CALF_STRETCH -> Scene(Camera(-16f, 34f, 262f), setOf(NEAR_SHIN), { wall(97f); floor() }) { t ->
        val leg = mix(68.5f, 60f, t)
        Pose(
            P(0f, ANKLE) + aim(leg) * LEG, mix(77f, 72f, t), Hold(P(92.8f, 126f, 18f), aim(90f)),
            Swing(leg + 180f, leg + 180f, FLAT), farLeg = foot(54f),
        )
    }
    Move.DEEP_BREATH -> Scene(Camera(90f, 0f, 266f), emptySet(), held = { lungs(it) }) { t ->
        standing(Swing(-88f, -86f, out = mix(11f, 30f, t)), shrug = 2.5f * t, breath = t)
    }
}

private fun slide(hipsOut: Float, heelOut: Float, arrow: Stage.() -> Unit) = Scene(
    Camera(14f, 50f, 212f, 0.3f), setOf(NEAR_THIGH, GLUTE), { floor(); towel(it) }, cue = { arrow() },
) { t -> bridge(mix(203f, hipsOut, t), P(mix(82f, heelOut, t), mix(ANKLE + 1f, 10f, t), 10f), mix(12f, 72f, t)) }

// Drawing -------------------------------------------------------------------------------------------------------------

private const val SEAT = 43f

private val CUT = Stroke(GAP * 2f)
private val LINE = Stroke(2.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Draws people and props in centimetres; y grows downwards here because this is the screen side. */
internal class Stage(
    private val scope: DrawScope,
    private val camera: Camera,
    private val ink: Color,
    private val soft: Color,
    private val accent: Color,
) {
    private val path = Path()
    private val faint = soft.copy(alpha = soft.alpha * 0.7f)
    private val yaw = aim(camera.yaw)
    private val pitch = aim(camera.pitch)

    private fun depth(p: P) = p.x * yaw.y + p.z * yaw.x

    private fun at(p: P) = Offset(p.x * yaw.x - p.z * yaw.y, depth(p) * pitch.y - p.y * pitch.x)

    private inline fun fill(color: Color, cut: Boolean = false, build: Path.() -> Unit) {
        path.rewind()
        path.build()
        if (cut) cutOut(path, color)
        scope.drawPath(path, color)
    }

    /** Clears a thin gap around [shape], and the space under it when [color] would let things show through. */
    private fun cutOut(shape: Path, color: Color) {
        scope.drawPath(shape, Color.Black, style = CUT, blendMode = BlendMode.Clear)
        if (color.alpha < 1f) scope.drawPath(shape, Color.Black, blendMode = BlendMode.Clear)
    }

    // Person

    fun mannequin(scene: Scene, body: Skeleton) {
        val work = scene.work
        val farInk = if (camera.evenSides) ink else soft
        val farAccent = if (camera.evenSides) accent else lerp(accent, soft, 0.35f)
        fun near(part: Part) = if (part in work) accent else ink
        fun far(part: Part) = if (part in work) farAccent else farInk

        if (!camera.evenSides) arm(body.farArm, far(FAR_ARM))
        leg(body.farLeg, far(FAR_THIGH), far(FAR_SHIN))
        if (camera.evenSides) leg(body.nearLeg, near(NEAR_THIGH), near(NEAR_SHIN))
        torso(body, work)
        if (!camera.evenSides) leg(body.nearLeg, near(NEAR_THIGH), near(NEAR_SHIN))
        scene.held(this, body)
        // Seen from the front, whichever hand is closer to the viewer goes on top.
        val farHandOnTop = camera.evenSides && depth(body.farArm.end) > depth(body.nearArm.end)
        if (camera.evenSides && !farHandOnTop) arm(body.farArm, far(FAR_ARM))
        arm(body.nearArm, near(NEAR_ARM))
        if (farHandOnTop) arm(body.farArm, far(FAR_ARM))
    }

    private fun arm(b: Bones, color: Color) {
        // A fully folded arm would melt into a stump, so then the forearm gets its own outline.
        val folded = (b.joint - b.root).unit() dot (b.end - b.joint).unit() < -0.88f
        fun Path.upper() = capsule(at(b.root), 5.9f, at(b.joint), 5f)
        fun Path.lower() {
            capsule(at(b.joint), 5f, at(b.end), 3.9f)
            capsule(at(b.end), 3.9f, at(b.end + b.tip * 7f), 4f)
        }
        if (folded) {
            fill(color, cut = true) { upper() }
            fill(color, cut = true) { lower() }
        } else {
            fill(color, cut = true) { upper(); lower() }
        }
    }

    private fun leg(b: Bones, thigh: Color, shin: Color) {
        val ankle = at(b.end)
        val heel = at(b.end + turn(HEEL_AT, b.tip))
        val toe = at(b.end + turn(TOE_AT, b.tip))
        fun Path.upper() = capsule(at(b.root), THIGH_RADIUS, at(b.joint), 6.8f)
        fill(shin, cut = true) {
            capsule(at(b.joint), 6.8f, ankle, 4.7f)
            capsule(ankle, 4.7f, heel, 4.2f)
            capsule(ankle, 4.2f, toe, TOE_RADIUS)
            capsule(heel, 4.2f, toe, TOE_RADIUS)
            if (thigh == shin) upper()
        }
        if (thigh != shin) fill(thigh, cut = true) { upper() }
    }

    private fun torso(body: Skeleton, work: Set<Part>) {
        // Seen from the front in a plank the head hangs in front of the chest and needs its own outline.
        val headInFront = depth(body.head) - depth(body.chest) > 15f
        val breath = body.pose.breath
        val ribs = RIB_RADIUS + 2.5f * breath
        val nearTop = at(body.chest + P(0f, 0f, 9f + 2f * breath))
        val farTop = at(body.chest - P(0f, 0f, 9f + 2f * breath))
        val nearLow = at(body.pelvis + P(0f, 0f, HIP_Z))
        val farLow = at(body.pelvis - P(0f, 0f, HIP_Z))
        // In a side view the far hip is a touch smaller, or a sliver of it would show past the near thigh.
        val farHip = if (camera.evenSides) HIP_RADIUS else THIGH_RADIUS
        val shape = Path().apply {
            capsule(nearTop, ribs, nearLow, HIP_RADIUS)
            capsule(farTop, ribs, farLow, farHip)
            capsule(nearTop, ribs, farTop, ribs)
            capsule(nearLow, HIP_RADIUS, farLow, farHip)
            quad(nearTop, farTop, farLow, nearLow)
            capsule(at(body.chest), 5.2f, at(body.head), 5.2f)
            if (!headInFront) head(body)
        }
        cutOut(shape, ink)
        scope.drawPath(shape, ink)

        fun muscle(center: P, halfWidth: Float, radius: Float) = fill(accent) {
            capsule(at(center + P(0f, 0f, halfWidth)), radius, at(center - P(0f, 0f, halfWidth)), radius)
        }
        scope.clipPath(shape) {
            if (CHEST in work) muscle(body.chest + body.front * 11f - body.up * 8f, 6f, 12f)
            if (BACK in work && camera.showsBack) shoulderBlades(body)
            if (BACK in work && !camera.showsBack) muscle(body.chest - body.front * 9f - body.up * 9f, 9f, 11f)
            if (LATS in work) lats(body)
            if (CORE in work) muscle(body.pelvis + body.up * 20f, 8f, 17f)
            if (GLUTE in work) muscle(body.pelvis - body.front * 9f, 5f, 12f)
        }
        if (headInFront) fill(ink, cut = true) { head(body) }
    }

    /** Seen from behind: two blades that follow the shoulders and close in on the spine. */
    private fun shoulderBlades(body: Skeleton) {
        val pull = body.pose.squeeze
        fill(accent) {
            for (side in listOf(-1f, 1f)) {
                val top = body.chest + body.up * (body.pose.shrug - 5f) + P(0f, 0f, side * mix(12.5f, 9f, pull))
                val tip = body.chest + body.up * (body.pose.shrug - 20f) + P(0f, 0f, side * mix(10.5f, 5.5f, pull))
                capsule(at(top), 5.6f, at(tip), 2.6f)
            }
        }
    }

    /** Seen from the front: the edge of the back from the armpits to the waist. */
    private fun lats(body: Skeleton) = fill(accent) {
        for (side in listOf(-1f, 1f)) {
            val armpit = body.chest - body.up * 8f + P(0f, 0f, side * 21f)
            val waist = body.pelvis + body.up * 13f + P(0f, 0f, side * 19f)
            capsule(at(armpit), 6f, at(waist), 2.6f)
        }
    }

    private fun Path.head(body: Skeleton) {
        val nose = body.head + body.face * 12.6f - aim(body.pose.head) * 1.5f
        circle(at(body.head), HEAD)
        capsule(at(body.head + body.face * 6f), 5f, at(nose), 1.9f)
    }

    /** Two lungs that fill with the breath. */
    fun lungs(body: Skeleton) {
        val size = mix(0.74f, 1.12f, body.pose.breath)
        val middle = body.chest - body.up * 11f
        fill(accent) {
            for (side in listOf(-1f, 1f)) {
                val top = middle + body.up * (9f * size) + P(0f, 0f, side * 5.5f * size)
                val base = middle - body.up * (6f * size) + P(0f, 0f, side * 7.8f * size)
                capsule(at(top), 3.4f * size, at(base), 6f * size)
            }
        }
    }

    // Props

    fun floor() {
        val half = camera.width / 2f - 8f
        scope.drawLine(faint, Offset(camera.centre - half, 1.4f), Offset(camera.centre + half, 1.4f), 2.8f, StrokeCap.Round)
    }

    /** Straight-edged furniture: from this low camera every box is a rectangle. */
    private fun Path.box(x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float, round: Float = 1.5f) {
        val a = at(P(x0, y1, z1))
        val b = at(P(x1, y0, z0))
        val c = at(P(x0, y0, z0))
        val d = at(P(x1, y0, z1))
        val left = minOf(a.x, b.x, c.x, d.x)
        val right = maxOf(a.x, b.x, c.x, d.x)
        addRoundRect(RoundRect(left, a.y, right, b.y, CornerRadius(round)))
    }

    private fun Path.posts(x: Float, z: Float, height: Float) {
        for (side in listOf(-1f, 1f)) box(x, x + 4f, 0f, height, side * z - 2f, side * z + 2f)
    }

    fun wall(x: Float) {
        val top = min(172f, -camera.frame.top - 6f)
        fill(faint) { box(x, x, 0f, top, -26f, 26f, 0f) }
        fill(soft) { box(x, x + 9f, 0f, top, 26f, 26f, 0f) }
    }

    fun desk(x: Float) = fill(faint, cut = true) {
        box(x, x + 62f, 69f, 74f, -28f, 28f)
        posts(x + 5f, 24f, 69f)
        posts(x + 53f, 24f, 69f)
    }

    /** [back] says on which side the backrest stands: -1 behind, 1 in front, 0 along the far side. */
    fun chair(from: Float, to: Float, back: Int, z: Float = 0f) = fill(faint, cut = true) {
        box(from, to, SEAT - 5f, SEAT, z - 19f, z + 19f, 2f)
        for (x in listOf(from + 1f, to - 5f)) for (side in listOf(-16f, 16f)) {
            box(x, x + 4f, 0f, SEAT - 5f, z + side - 2f, z + side + 2f)
        }
        // The backrest: two posts and a top board in one upright plane, [a] to [b] being the part of its width.
        fun rest(a: Float, b: Float, y0: Float, y1: Float) {
            val x = if (back < 0) from - 3f else to - 1f
            if (back == 0) box(mix(from, to, a), mix(from, to, b), y0, y1, z - 19f, z - 16f)
            else box(x, x + 4f, y0, y1, z + mix(-18f, 18f, a), z + mix(-18f, 18f, b))
        }
        rest(0f, 1f, SEAT + 19f, SEAT + 40f)
        rest(0f, 0.09f, SEAT - 1f, SEAT + 30f)
        rest(0.91f, 1f, SEAT - 1f, SEAT + 30f)
    }

    fun posts() = fill(faint) { posts(-2f, 64f, BAR) }

    fun bar() = fill(soft, cut = true) { capsule(at(P(0f, BAR, 68f)), 2.4f, at(P(0f, BAR, -68f)), 2.4f) }

    /** Lies a little behind the middle, because a body on it is seen that much higher. */
    fun mat(from: Float, to: Float, half: Float) {
        val corner = at(P(from, 0f, -half - 8f))
        val opposite = at(P(to, 0f, half - 8f))
        fill(faint) { addRoundRect(RoundRect(corner.x, corner.y, opposite.x, opposite.y, CornerRadius(6f))) }
    }

    fun towel(body: Skeleton) = fill(lerp(soft, ink, 0.2f)) {
        val x = body.nearLeg.end.x
        box(x - 10f, x + 14f, 0f, 2.6f, -14f, 14f, 1.3f)
    }

    /** Hangs from the near hand, or between both hands when they do the same. */
    fun backpack(body: Skeleton) {
        val wrist = body.nearArm.end
        val top = at(P(wrist.x, wrist.y - 5f, if (body.pose.farArm === body.pose.nearArm) 0f else wrist.z))
        fill(soft, cut = true) { addRoundRect(RoundRect(top.x - 15f, top.y + 6f, top.x + 15f, top.y + 38f, CornerRadius(8f))) }
        scope.drawArc(soft, 180f, 180f, false, Offset(top.x - 6f, top.y - 1f), Size(12f, 16f), style = LINE)
        fill(lerp(soft, ink, 0.25f)) {
            addRoundRect(RoundRect(top.x - 10f, top.y + 20f, top.x + 10f, top.y + 33f, CornerRadius(4f)))
        }
    }

    // Cues

    private fun arrow(from: Offset, to: Offset, both: Boolean = false) {
        scope.drawLine(accent, from, to, LINE.width, StrokeCap.Round)
        arrowHead(to, to - from)
        if (both) arrowHead(from, from - to)
    }

    private fun arrowHead(tip: Offset, direction: Offset) {
        val back = direction / direction.getDistance() * 5.5f
        val side = Offset(-back.y, back.x) * 0.8f
        path.rewind()
        path.moveTo(tip.x - back.x + side.x, tip.y - back.y + side.y)
        path.lineTo(tip.x, tip.y)
        path.lineTo(tip.x - back.x - side.x, tip.y - back.y - side.y)
        scope.drawPath(path, accent, style = LINE)
    }

    fun rockingArrow() = arrow(Offset(2f, -84f), Offset(40f, -84f), both = true)

    fun slideArrow(both: Boolean) = arrow(Offset(82f, 14f), Offset(124f, 14f), both)

    fun slowDownArrow() = arrow(Offset(-46f, 60f - BAR), Offset(-46f, 110f - BAR))

    fun shouldersDownArrows() = listOf(-40f, 40f).forEach { arrow(Offset(it, 42f - BAR), Offset(it, 66f - BAR)) }

    fun shoulderLoops() = listOf(-1f, 1f).forEach { side ->
        // From the ribs up over the shoulder and down behind: a backward circle.
        val box = Rect(Offset(side * 68f, -140f), 11f)
        val start = 90f + side * 50f
        val sweep = side * 270f
        scope.drawArc(accent, start, sweep, false, box.topLeft, box.size, style = LINE)
        val end = aim(start + sweep)
        val heading = aim(start + sweep + side * 72f)
        arrowHead(box.center + Offset(end.x, end.y) * 11f, Offset(heading.x, heading.y))
    }

    /** A breeze under the face: it grows while breathing out and disappears into the ribcage while breathing in. */
    fun breeze(body: Skeleton) {
        val air = 1f - body.pose.breath
        val mouth = at(body.head + body.face * 12f)
        path.rewind()
        for (line in 0..1) {
            val wave = (7f + 9f * air) / (1f + 0.35f * line)
            path.moveTo(mouth.x + 5.5f, mouth.y + 1.5f + 6f * line)
            path.relativeQuadraticTo(wave / 4f, -3.4f, wave / 2f, 0f)
            path.relativeQuadraticTo(wave / 4f, 3.4f, wave / 2f, 0f)
        }
        scope.drawPath(path, accent.copy(alpha = accent.alpha * air), style = LINE)
    }

    /** Both hands seen from above, thumbs and forefingers touching. */
    fun diamondHands(center: Offset) {
        for (side in listOf(-1f, 1f)) fill(accent) {
            fun finger(x0: Float, y0: Float, x1: Float, y1: Float, r0: Float, r1: Float) =
                capsule(center + Offset(side * x0, y0), r0, center + Offset(side * x1, y1), r1)
            finger(15f, 2f, 19f, 9f, 7f, 6f)
            finger(20f, 10f, 31f, 24f, 5f, 5.4f)
            finger(11f, 0f, 2f, -14f, 2.6f, 2.1f)
            finger(13.5f, -2f, 7.2f, -18.5f, 2.6f, 2.1f)
            finger(17f, -3f, 12.8f, -18.5f, 2.6f, 2.1f)
            finger(20f, -1f, 18.6f, -14.5f, 2.4f, 1.9f)
            finger(13f, 7f, 2.2f, 9f, 3f, 2.3f)
        }
    }
}

private fun Path.circle(c: Offset, r: Float) = addOval(Rect(c, r), Path.Direction.Clockwise)

/** A round-ended limb that may be thicker at one end. All pieces wind the same way, so they merge into one shape. */
private fun Path.capsule(a: Offset, ra: Float, b: Offset, rb: Float) {
    val length = hypot(b.x - a.x, b.y - a.y)
    if (length <= abs(ra - rb) + 0.01f) return if (ra > rb) circle(a, ra) else circle(b, rb)
    val heading = atan2(b.y - a.y, b.x - a.x) / DEGREE
    val half = acos((ra - rb) / length) / DEGREE
    arcTo(Rect(a, ra), heading + half, 360f - 2f * half, forceMoveTo = true)
    arcTo(Rect(b, rb), heading - half, 2f * half, forceMoveTo = false)
    close()
}

private fun Path.quad(a: Offset, b: Offset, c: Offset, d: Offset) {
    val clockwise = (c.x - a.x) * (d.y - b.y) - (c.y - a.y) * (d.x - b.x) > 0f
    val second = if (clockwise) b else d
    val fourth = if (clockwise) d else b
    moveTo(a.x, a.y)
    lineTo(second.x, second.y)
    lineTo(c.x, c.y)
    lineTo(fourth.x, fourth.y)
    close()
}
