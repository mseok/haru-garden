package dev.mseok.harugarden.workout

import kotlin.math.ceil

enum class Tone { REP, LAST_REP, TICK, GO, DONE }

/** Something to hear. With the voice on, [say] is spoken and the tone is only added for TICK and DONE. */
data class Cue(val say: String? = null, val tone: Tone? = null)

private val COUNT = listOf("", "하나", "둘", "셋", "넷", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열하나", "열둘", "열셋", "열넷", "열다섯")
private val TIMES = listOf("", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열한", "열두", "열세", "열네", "열다섯")
private fun times(n: Int) = TIMES.getOrNull(n)?.ifEmpty { null } ?: "$n"

/** "여덟 번", "한쪽에 여섯 번씩", "다섯 호흡". Written out because a speech engine reads "8번" as a name, not a number of times. */
fun spoken(target: Int, unit: RepUnit) = when (unit) {
    RepUnit.PER_SIDE -> "한쪽에 ${times(target)} 번씩"
    RepUnit.BREATH -> "${times(target)} 호흡"
    RepUnit.SECONDS -> "${target}초"
    RepUnit.REP -> "${times(target)} 번"
}

/** What to do with the last seconds before a set. */
val Move.ready: String get() = when (this) {
    Move.WALL_PUSHUP -> "벽을 짚어요."
    Move.DESK_PUSHUP -> "책상을 짚어요."
    Move.CHAIR_PUSHUP -> "의자를 벽에 붙이고 짚어요."
    Move.PUSHUP, Move.DIAMOND_PUSHUP, Move.SHOULDER_TAP -> "손을 짚고 엎드려요."
    Move.PRONE_W -> "바닥에 엎드려요."
    Move.BACKPACK_ROW -> "가방을 두 손으로 들어요."
    Move.ONE_ARM_BACKPACK_ROW -> "왼손에 가방을 들고 의자를 짚어요."
    Move.SCAP_PULL, Move.PULLUP -> "철봉을 잡아요."
    Move.ASSISTED_PULLUP -> "의자에 발을 얹고 철봉을 잡아요."
    Move.NEGATIVE_PULLUP -> "의자를 딛고 철봉 위로 올라가요."
    Move.CHAIR_SQUAT -> "의자 앞에 서요."
    Move.SQUAT, Move.RDL -> "발을 어깨너비로 벌리고 서요."
    Move.SPLIT_SQUAT -> "왼발을 앞에 두고 서요."
    Move.BULGARIAN_SQUAT -> "왼발로 서고 오른발등을 의자에 얹어요."
    Move.SHRIMP_SQUAT, Move.SINGLE_LEG_RDL -> "왼발로 서요."
    Move.BRIDGE -> "누워서 무릎을 세워요."
    Move.SLIDE_NEGATIVE, Move.SLIDE_CURL -> "양말을 신고 누워서 무릎을 세워요."
    Move.HEEL_TAP, Move.DEAD_BUG -> "누워서 다리를 들어요."
    Move.BIRD_DOG -> "네 발로 엎드려요."
    Move.PLANK -> "팔꿈치를 짚고 엎드려요."
    else -> "자세를 잡아요."
}

/** The same for the other side. */
fun Move.ready(right: Boolean): String = if (right) ready.split("오른").joinToString("왼") { it.replace("왼", "오른") } else ready

/** Things to have within reach. */
val Move.gear: List<String> get() = when (this) {
    Move.DESK_PUSHUP -> listOf("책상")
    Move.CHAIR_PUSHUP, Move.CHAIR_SQUAT, Move.BULGARIAN_SQUAT -> listOf("의자")
    Move.BACKPACK_ROW -> listOf("책 넣은 가방")
    Move.ONE_ARM_BACKPACK_ROW -> listOf("책 넣은 가방", "의자")
    Move.SCAP_PULL, Move.PULLUP -> listOf("철봉")
    Move.ASSISTED_PULLUP, Move.NEGATIVE_PULLUP -> listOf("철봉", "의자")
    Move.SLIDE_NEGATIVE, Move.SLIDE_CURL -> listOf("양말")
    else -> emptyList()
}
fun Plan.gear(): List<String> = blocks.flatMap { it.move.gear }.distinct()

/** Decides what to say. Call [listen] after every tick; it compares the run with how it was the last time. */
class Coach(private val run: WorkoutRun) {
    private var index = -1
    private var phase: Phase? = null
    private var rep = 0
    private var secondSide = false
    private var breath = ""
    private var left = Int.MAX_VALUE
    private var asked = false
    private var paused = false
    private var ended = false

    fun listen(): Cue? {
        if (run.summary != null || run.asking) {
            if (ended) return null
            ended = true
            return if (run.summary?.symptom == true) Cue("앉거나 누워서 쉬세요. 가라앉지 않으면 바로 일일구에 전화하세요.") else if (run.asking) Cue("다 했어요. 어땠는지만 골라 주세요.", Tone.DONE) else Cue("수고했어요.", Tone.DONE)
        }
        if (run.paused) return if (run.idle && !paused) { paused = true; Cue("아직 하고 있나요? 화면을 한 번 눌러 주세요.", Tone.DONE) } else { paused = true; null }
        val resumed = paused; paused = false
        val step = run.step
        val entered = run.index != index
        val before = run.steps.getOrNull(index)
        val back = entered && run.index < index
        index = run.index
        if (entered) left = Int.MAX_VALUE
        return when (step) {
            is Step.Hold -> hold(step, entered, before)
            is Step.Work -> set(step, entered && !back, before, resumed || back)
            is Step.Rest -> rest(step, entered, before)
            is Step.Rate -> if (entered && phase != Phase.OVER) Cue(question("${wrote()} "), Tone.DONE).also { phase = null } else { phase = null; null }
        }
    }

    private fun hold(step: Step.Hold, entered: Boolean, before: Step?): Cue? {
        val name = "${step.timed.move.label}, ${step.timed.seconds}초."
        if (entered) return Cue(if (before == null && step.warmup) "몸풀기부터 할게요. $name" else if (!step.warmup && (before as? Step.Hold)?.warmup != false) "이제 마무리예요. $name" else name, Tone.GO)
        val now = ceil(step.timed.seconds - run.elapsed).toInt()
        val was = left; left = now
        if (was == Int.MAX_VALUE || now == was) return null
        if (step.timed.move == Move.CALF_STRETCH && now == step.timed.seconds / 2) return Cue("발을 바꿔요.", Tone.GO)
        return if (now in 1..3) Cue(tone = Tone.TICK) else null
    }

    private fun set(step: Step.Work, entered: Boolean, before: Step?, resumed: Boolean): Cue? {
        val block = run.plan.blocks[step.block]; val move = block.move
        val now = run.moment(step)
        val newPhase = entered || now.phase != phase
        val newSide = now.secondSide != secondSide
        val newRep = now.rep != rep
        val cue = if (now.phase == Phase.GOING) poseAt(move, now.seconds).cue else ""
        val out = cue != breath && cue.startsWith("내쉬")
        phase = now.phase; rep = now.rep; secondSide = now.secondSide; breath = cue
        if (entered || newPhase) left = Int.MAX_VALUE
        val counting = now.phase == Phase.READY || now.phase == Phase.TURN
        val second = ceil(now.left).toInt(); val was = left
        if (counting) left = second
        return when {
            entered && before !is Step.Rest -> Cue("이제 ${move.label}, ${spoken(block.target, move.unit)}. ${move.ready}")
            entered && now.left > LEAD_IN + 0.5f -> Cue("${move.label}. ${move.ready}")
            entered -> null
            resumed && now.phase == Phase.READY -> Cue("다시 할게요. ${move.ready(now.secondSide)}")
            now.phase == Phase.TURN && newPhase -> Cue(if (turnSeconds(move) >= 4f) "이제 오른쪽이에요. 자세를 바꿔요." else "오른쪽.", Tone.GO)
            counting -> if (second != was && second in 1..3 && (now.phase == Phase.READY || turnSeconds(move) >= 4f)) Cue(tone = Tone.TICK) else null
            now.phase == Phase.OVER -> if (newPhase) over() else null
            newPhase || newRep || newSide -> {
                val last = now.rep == block.target && block.target > 1 && (move.unit != RepUnit.PER_SIDE || now.secondSide)
                val number = if (last) "마지막" else COUNT.getOrElse(now.rep) { "${now.rep}" }
                val side = if (newSide && turnSeconds(move) == 0f) "오른쪽, " else ""
                Cue(side + number + if (out && saysBreath(step, now)) ", 내쉬고" else "", if (newPhase) Tone.GO else if (last) Tone.LAST_REP else Tone.REP)
            }
            out && saysBreath(step, now) -> Cue("내쉬고")
            else -> null
        }
    }

    /** Every repetition in the first set of a movement, then only the first two, so that it does not turn into noise. */
    private fun saysBreath(step: Step.Work, now: Moment) = step.set == 1 || now.rep <= 2

    private fun over(): Cue = when (run.ahead().firstOrNull()) {
        is Step.Rate -> Cue(question("끝! "), Tone.DONE)
        is Step.Rest -> Cue("끝! 쉬어요. ${following()}", Tone.DONE)
        else -> Cue("끝!", Tone.DONE)
    }

    private fun question(start: String): String = (start + "쉬면서 어땠는지 골라 주세요." + if (asked) "" else " 안 골라도 넘어가요.").also { asked = true }

    private fun wrote(): String = run.lastCount()?.let { "${times(it)} 번으로 적었어요." }.orEmpty()

    private fun following(): String = when (val next = run.ahead().firstOrNull { it is Step.Work || it is Step.Hold }) {
        is Step.Work -> run.plan.blocks[next.block].let { "다음은 ${it.move.label}, ${spoken(it.target, it.move.unit)}." }
        is Step.Hold -> "다음은 ${next.timed.move.label}."
        else -> ""
    }

    private fun rest(step: Step.Rest, entered: Boolean, before: Step?): Cue? {
        val automatic = phase == Phase.OVER; phase = null
        val now = ceil(step.seconds - run.elapsed).toInt()
        val was = left; left = now
        val next = run.ahead().firstOrNull { it is Step.Work } as? Step.Work
        val ready = next?.let { run.plan.blocks[it.block].move.ready }.orEmpty()
        if (entered) return when {
            before is Step.Rate -> Cue(following() + if (now <= GET_READY) " $ready" else "")
            automatic -> null // Said while the set was ending.
            else -> Cue("${wrote()} 쉬어요. ${following()}", Tone.DONE)
        }
        if (now == GET_READY.toInt() && was > now) {
            return Cue("10초 남았어요. $ready".trim(), Tone.TICK)
        }
        return null
    }
}
