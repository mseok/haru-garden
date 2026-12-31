package dev.mseok.harugarden.workout

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mseok.harugarden.data.LadderState
import dev.mseok.harugarden.data.Session
import kotlin.math.floor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Seconds to get into position before a set that follows a rest. The rest itself already said what comes next. */
const val LEAD_IN = 4f
/** The same after a tap on the phone, which is a metre or two away from the mat. */
const val LEAD_IN_FROM_PHONE = 8f
/** The same when no rest came before: the chair or the bag still has to be fetched. */
const val LEAD_IN_NO_REST = 15f
/** Between the last paced repetition and moving on, for someone a little slower than the pacer. It is part of the rest. */
const val GRACE = 5f
/** A rest is never shorter than this, and this long before its end the next movement is said again. */
const val GET_READY = 10f
/** How long "어땠어요?" waits when no rest follows it. */
const val LAST_ANSWER = 20f
/** Coming back within this time during a rest goes on by itself. In milliseconds, like the next one. */
private const val SHORT_TRIP = 10 * 60_000L
/** An interrupted workout waits this long for the user. After that it is over, and what was done is saved. */
const val GO_ON_WITHIN = 2 * 60 * 60_000L

data class Change(val state: LadderState, val offer: Offer)

/** What to show when a session is over. */
data class Summary(val session: Session, val ladders: List<LadderState>, val offers: List<Change>, val symptom: Boolean)

/** READY: getting into position. GOING: the pacer counts. TURN: changing sides. OVER: all counted, moves on by itself. */
enum class Phase { READY, GOING, TURN, OVER }

/**
 * Where a set is right now. [rep] is the repetition being done, from 1. [seconds] is the time inside the current side,
 * for the figure. [left] counts down to the next phase in READY, TURN and OVER.
 */
data class Moment(val phase: Phase, val rep: Int, val secondSide: Boolean, val seconds: Float, val left: Float)

/** An interrupted workout, as written to the phone, so that it can go on after Android closed the app. */
@Serializable
data class SavedRun(
    val plan: Plan, val day: Long, val startedAt: Long, val savedAt: Long, val index: Int, val total: Float,
    val done: List<Done>, val ratings: Map<Int, Rating>, val dropped: List<Int>, val unanswered: List<Int>, val asking: Boolean = false,
) {
    @Serializable data class Done(val block: Int, val set: Int, val reps: Int)
    fun recent(now: Long) = now - savedAt < GO_ON_WITHIN

    companion object {
        /** Null for a text this version of the app does not understand. The draft next to it is saved then. */
        fun read(text: String): SavedRun? = runCatching { Json.decodeFromString<SavedRun>(text) }.getOrNull()
    }
}

/** One workout in progress. Time is pushed in by [tick], so it is the same on screen and in a test. */
class WorkoutRun(val plan: Plan, private val states: Map<LadderId, LadderState>, val day: Long, private val startedAt: Long) {
    val steps = plan.steps()
    var index by mutableIntStateOf(0)
        private set
    /** Seconds into the current step. Negative while getting into position. */
    var elapsed by mutableFloatStateOf(if (steps.firstOrNull() is Step.Work) -LEAD_IN_NO_REST else 0f)
        private set
    /** Seconds until a set goes on after a pause. */
    var wait by mutableFloatStateOf(0f)
        private set
    var paused by mutableStateOf(false)
    var summary by mutableStateOf<Summary?>(null)
        private set
    /** Everything is done but some "어땠어요?" went by without an answer. They are asked again before saving. */
    var asking by mutableStateOf(false)
        private set
    /** Blocks whose rating question ran out. */
    val unanswered = mutableStateListOf<Int>()
    /** Paused by itself because two questions in a row got no answer: perhaps nobody is there, and sets must not be written down for them. */
    var idle by mutableStateOf(false)
        private set
    private var silent = 0
    private var total = 0f
    private var sinceStep = 0f
    /** Seconds of rest already taken when the next step starts. */
    private var rested = 0f
    private var lastSet: Step.Work? = null
    /** Repetitions on the left side when the user changed sides early. */
    private var leftSide: Int? = null
    /** Where a set was ended by hand before its last repetition, or its movement left out, so that a stray tap can be undone. */
    private var cut by mutableStateOf<Pair<Int, Float>?>(null)
    private val reps = mutableStateMapOf<Step.Work, Int>()
    private val ratings = mutableStateMapOf<Int, Rating>()
    private val dropped = mutableStateListOf<Int>()

    val step: Step get() = steps[index]
    /** What to say. Kept here so that a new window does not hear the current step again. */
    val coach by lazy { Coach(this) }

    fun tick(seconds: Float) {
        if (paused || summary != null) return
        sinceStep += seconds
        if (asking) return
        total += seconds
        if (wait > 0f) { wait -= seconds; return }
        elapsed += seconds
        when (val now = step) {
            is Step.Hold -> if (elapsed >= now.timed.seconds) next()
            is Step.Rest -> if (elapsed >= now.seconds) next()
            is Step.Work -> if (elapsed >= length(now) + GRACE) { rested = GRACE; record(now, minOf(leftSide ?: Int.MAX_VALUE, targetOf(now))); next() }
            is Step.Rate -> if (elapsed >= answerTime(now)) {
                unanswered += now.block
                val more = ahead().any { it is Step.Work }
                next()
                if (++silent >= 2 && more) { idle = true; paused = true }
            }
        }
    }

    private fun targetOf(work: Step.Work) = plan.blocks[work.block].target
    private fun side(work: Step.Work) = plan.blocks[work.block].let { it.target * secondsPerRep(it.move) }
    private fun turn(work: Step.Work) = plan.blocks[work.block].move.let { if (it.unit == RepUnit.PER_SIDE) turnSeconds(it) else 0f }
    /** Seconds from the first repetition to the end of the last one. */
    private fun length(work: Step.Work) = plan.blocks[work.block].setSeconds()

    fun moment(work: Step.Work): Moment {
        val block = plan.blocks[work.block]
        val rep = secondsPerRep(block.move); val side = side(work); val turn = turn(work)
        val twoSides = block.move.unit == RepUnit.PER_SIDE
        val t = elapsed
        fun going(seconds: Float, second: Boolean) = Moment(Phase.GOING, ((seconds / rep).toInt() + 1).coerceAtMost(block.target), second, seconds, 0f)
        return when {
            wait > 0f -> (if (twoSides && t >= side + turn) going(t - side - turn, true) else going(t.coerceAtLeast(0f), false)).copy(phase = Phase.READY, seconds = -wait, left = wait)
            t < 0f -> Moment(Phase.READY, 1, false, t, -t)
            t < side -> going(t, false)
            twoSides && t < side + turn -> Moment(Phase.TURN, 1, true, t - side - turn, side + turn - t)
            twoSides && t < side * 2 + turn -> going(t - side - turn, true)
            else -> Moment(Phase.OVER, block.target, twoSides, 0f, (length(work) + GRACE - t).coerceAtLeast(0f))
        }
    }

    /** Repetitions the pacer has finished so far in this set; both sides together for one-sided moves. */
    fun paced(work: Step.Work): Int {
        val target = targetOf(work); val rep = secondsPerRep(plan.blocks[work.block].move)
        val first = (elapsed / rep).toInt().coerceIn(0, target)
        if (plan.blocks[work.block].move.unit != RepUnit.PER_SIDE) return first
        return first + ((elapsed - side(work) - turn(work)) / rep).toInt().coerceIn(0, target)
    }

    fun onFirstSide(work: Step.Work): Boolean = plan.blocks[work.block].move.unit == RepUnit.PER_SIDE && elapsed < side(work)

    /** Starts the right side now, without the seconds for changing over. */
    fun otherSide() {
        val work = step as? Step.Work ?: return
        elapsed = side(work) + turn(work) + 0.01f
        sinceStep = 0f
    }

    /** Done with the left side before the pacer: change over now. */
    fun turnNow() {
        val work = step as? Step.Work ?: return
        if (!onFirstSide(work)) return
        leftSide = nearly(paced(work), targetOf(work))
        elapsed = side(work); sinceStep = 0f
        if (turn(work) == 0f) otherSide()
    }

    /** Skips what is left of getting into position, of changing sides or of a rest. */
    fun startNow() {
        when (val now = step) {
            is Step.Rest -> { next(); if (step is Step.Work) elapsed = -LEAD_IN_FROM_PHONE }
            is Step.Work -> when (moment(now).phase) {
                Phase.READY -> { wait = 0f; elapsed = elapsed.coerceAtLeast(0f); sinceStep = 0f }
                Phase.TURN -> otherSide()
                else -> Unit
            }
            else -> next()
        }
    }

    fun moreRest() { if (step is Step.Rest) elapsed -= 30f }

    fun repsOf(work: Step.Work): Int = reps[work] ?: targetOf(work)
    fun wrote(work: Step.Work): Boolean = work in reps
    fun adjust(work: Step.Work, by: Int) { silent = 0; reps[work] = (repsOf(work) + by).coerceIn(0, 99) }

    /** Ends the set and writes down [count] repetitions, all of them unless something else is given. */
    fun endSet(count: Int? = null) {
        val work = step as? Step.Work ?: return
        rested = 0f
        record(work, count ?: targetOf(work))
        next()
    }

    /** The big button during a set. In the last repetition it means "done"; earlier it writes down what the pacer had counted. */
    fun endHere() {
        val work = step as? Step.Work ?: return
        val count = counted(work)
        val at = index to elapsed
        endSet(count)
        if (count < targetOf(work) && summary == null) cut = at
    }

    /** Repetitions to write down if the set ended now. For one-sided moves the weaker side counts. */
    fun counted(work: Step.Work): Int {
        val target = targetOf(work)
        val now = if (plan.blocks[work.block].move.unit == RepUnit.PER_SIDE) paced(work) - target else paced(work)
        return minOf(leftSide ?: target, nearly(now.coerceAtLeast(0), target))
    }

    private fun nearly(done: Int, target: Int) = if (done >= target - 1) target else done
    private fun record(work: Step.Work, count: Int) { reps[work] = count; lastSet = work }

    /** What was written down for the set that just ended. */
    fun lastCount(): Int? = lastSet?.let { reps[it] }

    val canGoBack: Boolean get() = cut != null
    /** Undo for a set that was ended, or a movement that was left out, by a stray tap. */
    fun goBack() {
        val (at, seconds) = cut ?: return
        index = at; cut = null
        val work = step as Step.Work
        reps.remove(work)
        if (dropped.remove(work.block)) ratings.remove(work.block)
        elapsed = repStart(work, seconds); wait = LEAD_IN_FROM_PHONE; sinceStep = 0f
    }

    fun rate(rating: Rating) {
        val rate = step as? Step.Rate ?: return
        ratings[rate.block] = rating
        silent = 0
        next()
    }

    /** An answer given after the last step. The workout is saved with the last one. */
    fun rateLate(block: Int, rating: Rating) { sinceStep = 0f; ratings[block] = rating; unanswered.remove(block); if (unanswered.isEmpty()) closeQuestions() }
    /** "이건 안 했어요": the pacer went on without them. */
    fun notDone(block: Int) { sinceStep = 0f; reps.keys.filter { it.block == block }.forEach(reps::remove); unanswered.remove(block); if (unanswered.isEmpty()) closeQuestions() }
    fun closeQuestions() { if (asking) { asking = false; finish(plan.type, false) } }

    /** Runs what a button asks for, except the second half of a double tap, which would land on the next step's button. */
    fun press(action: () -> Unit) {
        if (paused || sinceStep < 0.35f) return
        silent = 0
        action()
    }

    /** Goes on after a pause. A set goes back to the start of the repetition it was in, with time to get into position. */
    fun resume() {
        paused = false; idle = false; silent = 0
        val work = step as? Step.Work ?: return
        when (moment(work).phase) {
            Phase.GOING -> { elapsed = repStart(work, elapsed); wait = LEAD_IN_FROM_PHONE }
            Phase.READY -> if (wait > 0f) wait = LEAD_IN_FROM_PHONE else elapsed = minOf(elapsed, -LEAD_IN_FROM_PHONE)
            Phase.TURN -> { elapsed = side(work) + turn(work); wait = LEAD_IN_FROM_PHONE }
            Phase.OVER -> Unit
        }
    }

    private fun repStart(work: Step.Work, at: Float): Float {
        val rep = secondsPerRep(plan.blocks[work.block].move)
        val from = if (plan.blocks[work.block].move.unit == RepUnit.PER_SIDE && at >= side(work) + turn(work)) side(work) + turn(work) else 0f
        val start = from + floor((at - from).coerceAtLeast(0f) / rep) * rep
        return if (start > 0f) start + 0.01f else 0f // Just inside, so that rounding cannot take a repetition away.
    }

    /** When the app was left, or 0 while it is on the screen. */
    var leftAt = 0L
        private set
    private var wasPaused = false
    fun leave(now: Long) {
        leftAt = now; wasPaused = paused
        if (!asking && summary == null) paused = true
    }
    fun comeBack(now: Long) {
        val away = now - leftAt
        if (leftAt == 0L || away >= GO_ON_WITHIN) return
        leftAt = 0L
        if (!wasPaused && away < SHORT_TRIP) backAfter(away / 1000f)
    }

    /** Time spent in another app, to change the music for example, still counts as rest. */
    fun backAfter(seconds: Float) {
        val limit = when (val now = step) { is Step.Rest -> now.seconds.toFloat(); is Step.Rate -> answerTime(now); else -> return }
        val before = elapsed
        elapsed = maxOf(elapsed, minOf(elapsed + seconds, limit - GET_READY))
        total += elapsed - before
        paused = false
    }

    /** "아파서 이 동작은 뺄게요": the sets done so far stay, the others are left out, and it counts as pain. */
    fun dropMove() {
        val work = step as? Step.Work ?: return
        val done = counted(work).let { if (it == targetOf(work)) paced(work).coerceAtMost(it) else it }
        if (done > 0 || work.set == 1) record(work, done) else lastSet = work
        val at = index to elapsed
        dropped += work.block
        ratings[work.block] = Rating.PAIN
        rested = 0f
        next()
        cut = at
    }

    private fun left(i: Int) = when (val it = steps[i]) {
        is Step.Work -> it.block !in dropped
        is Step.Rate -> it.block !in dropped
        is Step.Rest -> it.after.block !in dropped || it.after == lastSet
        is Step.Hold -> true
    }

    /** The steps still to come, without the ones left out. */
    fun ahead(): List<Step> = (index + 1..steps.lastIndex).filter(::left).map { steps[it] }

    fun answerTime(rate: Step.Rate): Float = if (ahead().firstOrNull() is Step.Rest) REST_SECONDS - GET_READY else LAST_ANSWER

    fun next() {
        val from = step
        if (from is Step.Rate) rested = elapsed
        sinceStep = 0f; wait = 0f; leftSide = null
        if (from !is Step.Work) cut = null
        val to = (index + 1..steps.lastIndex).firstOrNull(::left)
        if (to == null) return if (unanswered.isEmpty()) finish(plan.type, false) else asking = true
        index = to
        elapsed = when (val now = step) {
            is Step.Work -> if (from is Step.Rest) -LEAD_IN else -LEAD_IN_NO_REST
            is Step.Rate -> rested
            is Step.Rest -> rested.coerceAtMost(now.seconds - GET_READY)
            is Step.Hold -> 0f
        }
    }

    private val planned by derivedStateOf { plan.seconds(listOf(step) + ahead()) }
    /** Seconds until the end when nothing is tapped. */
    fun secondsLeft(): Float = planned - elapsed.coerceAtLeast(0f)

    /** True when stopping now leaves something worth keeping. */
    val hasWork: Boolean get() = reps.isNotEmpty() || total >= 120 || (step as? Step.Work)?.let { paced(it) > 0 } == true

    /** Stopping early still counts as the short version. Stopping because of a symptom counts the same, without comment. */
    fun stop(symptom: Boolean) {
        val type = early; asking = false
        (step as? Step.Work)?.let { if (it !in reps && counted(it) > 0) record(it, counted(it)) } // The set it was stopped in counts too.
        finish(type, symptom)
    }
    /** What the workout counts as when it ends now. In the cool-down and while the questions are open every set is over. */
    private val early get() = if (asking || step.let { it is Step.Hold && !it.warmup }) plan.type else SessionType.SHORT

    /** A symptom can come at any time, also after the last set. */
    fun feelsWrong() { summary.let { if (it == null) stop(true) else summary = it.copy(symptom = true) } }

    /** Takes back a stop: goes on where [saved] was, with the ladders as they were before. */
    fun again(saved: SavedRun) = from(saved, states)

    /** What stopping now would save, or null when there is nothing worth keeping. */
    fun draft(): Session? {
        if (summary != null || !hasWork) return null
        val now = (step as? Step.Work)?.takeIf { it !in reps && counted(it) > 0 } ?: return session(early)
        reps[now] = counted(now)
        return session(early).also { reps.remove(now) }
    }

    fun save(now: Long) = SavedRun(plan, day, startedAt, now, index, total, reps.map { (work, n) -> SavedRun.Done(work.block, work.set, n) }, ratings.toMap(), dropped.toList(), unanswered.toList(), asking)

    /** What was done of one movement, or null when nothing was. */
    fun log(block: Int): SetLog? = plan.blocks[block].let { b ->
        val done = (1..b.sets).mapNotNull { reps[Step.Work(block, it)] }
        if (done.isEmpty()) null else SetLog(b.ladder, b.move, b.target, done, ratings[block])
    }
    fun logs(): List<SetLog> = plan.blocks.indices.mapNotNull(::log)

    /** Puts right, after the end, what was written down for a movement. Without any sets it was not done. */
    fun correct(block: Int, done: List<Int>, rating: Rating?) {
        val ended = summary ?: return
        for (set in 1..plan.blocks[block].sets) done.getOrNull(set - 1).let { if (it == null) reps.remove(Step.Work(block, set)) else reps[Step.Work(block, set)] = it }
        if (rating == null) ratings.remove(block) else ratings[block] = rating
        finish(endedAs, ended.symptom)
    }

    /** What the user said to each offer of a different movement. */
    val answers = mutableStateMapOf<LadderId, Boolean>()
    /** The ladders of this session as they should be saved: moved by the ratings, and by the offers that were taken. */
    fun ladders(): List<LadderState> {
        val ended = summary ?: return emptyList()
        return plan.blocks.mapNotNull { block ->
            val taken = ended.offers.find { it.state.ladder == block.ladder && answers[block.ladder] == true }
            taken?.let { accept(it.state, it.offer) } ?: ended.ladders.find { it.ladder == block.ladder } ?: states[block.ladder]
        }
    }

    /** Strength work without a single set was only moving a little. */
    private fun session(type: SessionType) = Session(day = day, at = startedAt, minutes = Math.round(total / 60).coerceAtLeast(1), type = if (reps.isEmpty()) SessionType.LIGHT else type, sets = logs())

    private var endedAs = plan.type
    private fun finish(type: SessionType, symptom: Boolean) {
        endedAs = type
        val logs = logs()
        val results = logs.mapNotNull { log ->
            val state = states[log.ladder] ?: return@mapNotNull null
            when {
                log.rating == null -> null // Cut short.
                state.ladder.rungs[state.level].move == log.move -> progress(state, log)
                // An easier step after a long break says nothing about going up, but trouble with it does count.
                log.rating == Rating.PAIN || log.rating == Rating.HARD -> Progress(state, Offer.DOWN)
                else -> null
            }
        }
        summary = Summary(
            session(type),
            results.map { it.next }, results.mapNotNull { r -> r.offer?.let { Change(r.next.below(logs), it) } }, symptom,
        )
    }

    /** After a long break the movement was already one easier than the ladder says. If that one hurt, the offer starts below it. */
    private fun LadderState.below(logs: List<SetLog>) =
        if (level > 1 && logs.any { it.rating == Rating.PAIN && it.move == ladder.rungs[level - 1].move }) copy(level = level - 1) else this

    companion object {
        /** Goes on with an interrupted workout, paused at the start of the step it was in. */
        fun from(saved: SavedRun, states: Map<LadderId, LadderState>) = WorkoutRun(saved.plan, states, saved.day, saved.startedAt).apply {
            index = saved.index.coerceIn(steps.indices); total = saved.total
            saved.done.forEach { reps[Step.Work(it.block, it.set)] = it.reps }
            ratings.putAll(saved.ratings); dropped.addAll(saved.dropped); unanswered.addAll(saved.unanswered)
            elapsed = if (step is Step.Work) -LEAD_IN_NO_REST else 0f
            asking = saved.asking
            paused = !asking
        }
    }
}

/** Moves whose repetition starts with the effort: pulling up, lifting the hips. The others start by going down. */
private val EFFORT_FIRST = setOf(
    Move.PRONE_W, Move.BACKPACK_ROW, Move.ONE_ARM_BACKPACK_ROW, Move.SCAP_PULL, Move.ASSISTED_PULLUP, Move.PULLUP, Move.BRIDGE, Move.SHOULDER_TAP,
)

/**
 * Where the figure is at [seconds] into a set, and which half of the repetition that is. [air] is how full the lungs
 * are, from 0 to 1, or null when breathing does not follow the movement. It always goes the way [cue] says.
 */
data class Beat(val phase: Float, val cue: String, val air: Float? = null)

private fun breathesOut(cue: String) = "내쉬" in cue
private fun breathesIn(cue: String) = "들이쉬" in cue

fun poseAt(move: Move, seconds: Float): Beat {
    val length = if (move.unit == RepUnit.SECONDS) (if (move == Move.DEEP_BREATH || move == Move.CHEST_STRETCH || move == Move.CALF_STRETCH) 8f else 2.4f) else secondsPerRep(move)
    val outward = if (move in EFFORT_FIRST) move.lift else move.lower
    val back = if (move in EFFORT_FIRST) move.lower else move.lift
    if (seconds < 0) return Beat(0f, "자세 잡기")
    val t = (seconds % length) / length
    val firstHalf = when (move) {
        Move.NEGATIVE_PULLUP -> 0.5f // The second half is for climbing back up on the chair.
        Move.DEEP_BREATH -> 0.4f // A longer breath out than in.
        else -> 0.5f
    }
    val x = if (t < firstHalf) t / firstHalf else 1f - (t - firstHalf) / (1f - firstHalf)
    val eased = x * x * (3 - 2 * x)
    val air = if (breathesOut(outward)) 1f - eased else if (breathesIn(outward)) eased else null
    return Beat(eased, if (t < firstHalf) outward else back, air)
}
