package dev.mseok.harugarden.workout

import dev.mseok.harugarden.data.LadderState
import kotlinx.serialization.Serializable

/** One step of a ladder with the repetitions to start at and the ones to reach before moving on. */
data class Rung(val move: Move, val start: Int = 6, val top: Int = 12)

/**
 * Movement families from easy to hard, after the r/bodyweightfitness Recommended Routine. Two things differ on
 * purpose: 8 to 12 repetitions with some left over instead of 5 to 8 close to failure, and no weighted, maximal
 * or long-hold levels, because the plan has to be reasonable for someone with treated high blood pressure.
 */
enum class LadderId(val label: String, val rungs: List<Rung>) {
    PUSH("밀기", listOf(Rung(Move.WALL_PUSHUP, 8), Rung(Move.DESK_PUSHUP), Rung(Move.CHAIR_PUSHUP), Rung(Move.PUSHUP, 5), Rung(Move.DIAMOND_PUSHUP, 5))),
    ROW("당기기", listOf(Rung(Move.PRONE_W, 8), Rung(Move.BACKPACK_ROW, 8), Rung(Move.ONE_ARM_BACKPACK_ROW))),
    BAR("철봉", listOf(Rung(Move.SCAP_PULL, 5, 10), Rung(Move.ASSISTED_PULLUP, 5, 10), Rung(Move.NEGATIVE_PULLUP, 3, 6), Rung(Move.PULLUP, 2, 8))),
    SQUAT("스쿼트", listOf(Rung(Move.CHAIR_SQUAT, 8), Rung(Move.SQUAT, 8), Rung(Move.SPLIT_SQUAT), Rung(Move.BULGARIAN_SQUAT), Rung(Move.SHRIMP_SQUAT, 4, 10))),
    HINGE("엉덩이와 허벅지 뒤", listOf(Rung(Move.BRIDGE, 8), Rung(Move.RDL, 8), Rung(Move.SINGLE_LEG_RDL), Rung(Move.SLIDE_NEGATIVE, 5, 10), Rung(Move.SLIDE_CURL, 5, 10))),
    CORE("몸통", listOf(Rung(Move.HEEL_TAP), Rung(Move.DEAD_BUG), Rung(Move.BIRD_DOG), Rung(Move.PLANK, 3, 6), Rung(Move.SHOULDER_TAP, 4, 6))),
}

enum class Rating(val label: String) { EASY("쉬웠어요"), RIGHT("딱 좋았어요"), HARD("힘들었어요"), PAIN("아팠어요") }

@Serializable
data class SetLog(val ladder: LadderId, val move: Move, val target: Int, val reps: List<Int>, val rating: Rating? = null)

enum class Offer { UP, DOWN }

data class Progress(val next: LadderState, val offer: Offer? = null)

/**
 * How "was it easy?" changes the next session. Repetitions change by themselves; a different movement is only
 * offered, and [accept] applies it. Moving up needs two easy sessions in a row at the top of the range.
 */
fun progress(state: LadderState, log: SetLog): Progress {
    val rung = state.ladder.rungs[state.level]
    val completed = log.reps.isNotEmpty() && log.reps.all { it >= log.target }
    val offerDown = if (state.level > 0) Offer.DOWN else null
    return when {
        // There is no easier step below the first one, so there the repetitions come down instead.
        log.rating == Rating.PAIN -> Progress(state.copy(target = if (state.level == 0) maxOf(3, state.target * 2 / 3) else state.target, easyAtTop = 0, hardInRow = 0), offerDown)
        log.rating == Rating.HARD || !completed -> {
            val hard = state.hardInRow + 1
            val farBelow = (log.reps.firstOrNull() ?: 0) < rung.start - 1
            if (hard >= 2 || farBelow) {
                Progress(state.copy(target = maxOf(minOf(rung.start, state.target), state.target - 2), easyAtTop = 0, hardInRow = 0), offerDown)
            } else {
                Progress(state.copy(easyAtTop = 0, hardInRow = hard))
            }
        }
        log.rating == Rating.EASY && state.target >= rung.top -> {
            val easy = state.easyAtTop + 1
            val next = state.copy(easyAtTop = easy, hardInRow = 0)
            Progress(next, if (easy >= 2 && state.level < state.ladder.rungs.lastIndex) Offer.UP else null)
        }
        else -> {
            val step = if (log.rating == Rating.EASY) 2 else 1
            Progress(state.copy(target = minOf(rung.top, state.target + step), easyAtTop = 0, hardInRow = 0))
        }
    }
}

fun accept(state: LadderState, offer: Offer): LadderState {
    val level = (state.level + if (offer == Offer.UP) 1 else -1).coerceIn(state.ladder.rungs.indices)
    val rung = state.ladder.rungs[level]
    // Coming down lands in the middle of the easier range, so it does not feel like starting over.
    val target = if (offer == Offer.UP) rung.start else (rung.start + rung.top) / 2
    return LadderState(state.ladder, level, target)
}

/** FULL and SHORT are strength work. LIGHT is only warm-up style movement and never moves a ladder. */
enum class SessionType(val label: String) { FULL("제대로"), SHORT("짧게"), LIGHT("가볍게") }

@Serializable
data class Timed(val move: Move, val seconds: Int)
@Serializable
data class Block(val ladder: LadderId, val move: Move, val target: Int, val sets: Int)
@Serializable
data class Plan(val type: SessionType, val warmup: List<Timed>, val blocks: List<Block>, val cooldown: List<Timed>, val eased: Boolean = false)

/**
 * Today's session. Two full-body days alternate. A gap of a week takes one set off, and a gap of two weeks also
 * goes one level down for that session only.
 */
fun buildPlan(type: SessionType, states: Map<LadderId, LadderState>, strengthSessions: Int, daysSinceLast: Long?, hasBar: Boolean): Plan {
    if (type == SessionType.LIGHT) {
        return Plan(
            type,
            listOf(Timed(Move.MARCH, 90), Timed(Move.SHOULDER_CIRCLE, 45), Timed(Move.SKY_REACH_SQUAT, 45), Timed(Move.WRIST_PREP, 30)),
            emptyList(),
            listOf(Timed(Move.CHEST_STRETCH, 40), Timed(Move.CALF_STRETCH, 60), Timed(Move.DEEP_BREATH, 45)),
        )
    }
    val dayA = strengthSessions % 2 == 0
    val order = if (dayA) {
        listOf(LadderId.PUSH, LadderId.ROW, LadderId.SQUAT, LadderId.CORE)
    } else {
        listOf(LadderId.PUSH, if (hasBar) LadderId.BAR else LadderId.ROW, LadderId.HINGE, LadderId.CORE)
    }
    val longGap = daysSinceLast != null && daysSinceLast >= 14
    val gap = daysSinceLast != null && daysSinceLast >= 7
    val fullSets = (if (strengthSessions >= 6) 3 else 2) - (if (gap) 1 else 0)
    val blocks = order.take(if (type == SessionType.SHORT) 3 else 4).map { id ->
        val state = states[id] ?: LadderState(id, 0, id.rungs[0].start)
        val eased = if (longGap && state.level > 0) accept(state, Offer.DOWN) else state
        Block(id, id.rungs[eased.level].move, eased.target.coerceAtMost(id.rungs[eased.level].top), if (type == SessionType.SHORT) 1 else fullSets)
    }
    return if (type == SessionType.SHORT) {
        Plan(type, listOf(Timed(Move.MARCH, 40), Timed(Move.SHOULDER_CIRCLE, 20)), blocks, listOf(Timed(Move.SLOW_WALK, 40), Timed(Move.DEEP_BREATH, 30)), gap)
    } else {
        Plan(
            type,
            listOf(Timed(Move.MARCH, 90), Timed(Move.SHOULDER_CIRCLE, 45), Timed(Move.SKY_REACH_SQUAT, 45), Timed(Move.WRIST_PREP, 40)),
            blocks,
            listOf(Timed(Move.SLOW_WALK, 90), Timed(Move.CHEST_STRETCH, 40), Timed(Move.CALF_STRETCH, 60), Timed(Move.DEEP_BREATH, 45)),
            gap,
        )
    }
}

/** Seconds for one repetition, both halves. Slow enough to breathe with. */
fun secondsPerRep(move: Move): Float = when {
    move == Move.NEGATIVE_PULLUP -> 9f
    move.unit == RepUnit.BREATH -> 5f
    move == Move.SHOULDER_TAP -> 2.4f // The plank is held for the whole set, so it has to stay under 30 seconds.
    else -> 3.6f
}

/** Seconds for changing from the left side to the right. None in a plank, which would only get longer. */
fun turnSeconds(move: Move): Float = when (move) {
    Move.SHOULDER_TAP -> 0f
    Move.HEEL_TAP, Move.DEAD_BUG, Move.BIRD_DOG -> 2f
    else -> 6f
}

fun Block.setSeconds(): Float = target * secondsPerRep(move) * (if (move.unit == RepUnit.PER_SIDE) 2 else 1) + (if (move.unit == RepUnit.PER_SIDE) turnSeconds(move) else 0f)

const val REST_SECONDS = 60

/** How long [steps] take when nothing is tapped. "어땠어요?" is asked during the rest, so it adds nothing except after the last set. */
fun Plan.seconds(steps: List<Step> = steps()): Float = steps.mapIndexed { i, step ->
    when (step) {
        is Step.Hold -> step.timed.seconds.toFloat()
        is Step.Work -> blocks[step.block].setSeconds() + if (steps.getOrNull(i - 1) is Step.Rest) LEAD_IN else LEAD_IN_NO_REST
        is Step.Rest -> step.seconds.toFloat()
        is Step.Rate -> if (steps.getOrNull(i + 1) is Step.Rest) 0f else LAST_ANSWER
    }
}.sum()

fun Plan.minutes(): Int = Math.round(seconds() / 60).coerceAtLeast(1)

sealed interface Step {
    data class Hold(val timed: Timed, val warmup: Boolean) : Step
    data class Work(val block: Int, val set: Int) : Step
    /** Between sets. [after] is the set that just ended, so its count can be corrected while resting. */
    data class Rest(val after: Work, val seconds: Int) : Step
    /** Asked once per exercise, right after its last set. */
    data class Rate(val block: Int) : Step
}

/** Exercises run in pairs, one set of each in turn, so one part of the body rests while the other works. */
fun Plan.steps(): List<Step> = buildList {
    warmup.forEach { add(Step.Hold(it, true)) }
    val works = blocks.indices.chunked(2).flatMap { pair ->
        val rounds = pair.maxOf { blocks[it].sets }
        (1..rounds).flatMap { set -> pair.filter { set <= blocks[it].sets }.map { Step.Work(it, set) } }
    }
    works.forEachIndexed { i, work ->
        add(work)
        if (work.set == blocks[work.block].sets) add(Step.Rate(work.block))
        if (i < works.lastIndex) add(Step.Rest(work, REST_SECONDS))
    }
    cooldown.forEach { add(Step.Hold(it, false)) }
}

/** Starting levels from the few questions asked before the first workout. */
fun startingLadders(pushups: Int, pullups: Int?, squatsEasy: Boolean): List<LadderState> {
    fun at(id: LadderId, level: Int, target: Int = id.rungs[level].start) = LadderState(id, level, target)
    val push = when {
        pushups >= 20 -> at(LadderId.PUSH, 3, 12)
        pushups >= 12 -> at(LadderId.PUSH, 3, 8)
        pushups >= 5 -> at(LadderId.PUSH, 2, 8)
        pushups >= 1 -> at(LadderId.PUSH, 1, 8)
        else -> at(LadderId.PUSH, 0)
    }
    val trained = pushups >= 12
    return listOfNotNull(
        push,
        at(LadderId.ROW, if (trained) 1 else 0),
        pullups?.let { at(LadderId.BAR, if (it >= 3) 3 else if (it >= 1) 2 else 0) },
        at(LadderId.SQUAT, if (squatsEasy) (if (trained) 2 else 1) else 0),
        at(LadderId.HINGE, if (trained) 1 else 0),
        at(LadderId.CORE, if (trained) 1 else 0),
    )
}
