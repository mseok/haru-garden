package dev.mseok.harugarden

import dev.mseok.harugarden.data.LadderState
import dev.mseok.harugarden.workout.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CoachTest {
    private fun block(move: Move, target: Int, sets: Int, ladder: LadderId = LadderId.PUSH) = Block(ladder, move, target, sets)
    private fun plan(vararg blocks: Block, cooldown: List<Timed> = emptyList()) = Plan(SessionType.FULL, emptyList(), blocks.toList(), cooldown)
    private fun WorkoutRun.go(seconds: Float) { var left = seconds; while (left > 0f) { tick(0.05f); left -= 0.05f } }
    private fun WorkoutRun.until(max: Float = 5000f, stop: () -> Boolean) { var t = 0f; while (!stop() && t < max) { tick(0.05f); t += 0.05f }; assertTrue("never happened", stop()) }

    @Test fun `a whole session needs one tap at most and asks what was not answered`() {
        for (sessions in 0..7) for (level in 0..4) for (bar in listOf(true, false)) for (type in SessionType.entries) {
            val states = LadderId.entries.associateWith { id -> val l = level.coerceAtMost(id.rungs.lastIndex); LadderState(id, l, id.rungs[l].top) }
            val plan = buildPlan(type, states, sessions, 2, bar)
            val run = WorkoutRun(plan, states, 1, 0); val coach = Coach(run)
            var stops = 0; var t = 0f; while (run.summary == null && !run.asking && t < 4000f) { if (run.idle) { stops++; run.resume() }; run.tick(0.05f); coach.listen(); t += 0.05f }
            assertTrue("$type $stops", stops <= 1)
            assertEquals("$type $sessions $level", plan.seconds(), t, 8f)
            if (type != SessionType.LIGHT) {
                assertEquals(plan.blocks.indices.toList(), run.unanswered.toList())
                while (run.unanswered.isNotEmpty()) run.rateLate(run.unanswered.first(), Rating.RIGHT)
            }
            val done = run.summary!!; assertEquals(type, done.session.type); assertEquals(plan.blocks.size, done.ladders.size)
        }
    }

    @Test fun transcript() {
        val states = startingLadders(5, null, true).associateBy { it.ladder }
        val plan = buildPlan(SessionType.SHORT, states, 0, null, false)
        val run = WorkoutRun(plan, states, 1, 0); val coach = Coach(run); var t = 0f
        println("PLAN ${plan.minutes()} min gear ${plan.gear()} " + plan.blocks)
        while (run.summary == null && !run.asking) { if (run.idle) run.resume(); run.tick(1 / 60f); t += 1 / 60f; coach.listen()?.let { println("%6.1f  %-14s %-9s %s".format(t, run.step::class.simpleName, it.tone ?: "", it.say ?: "")) } }
        val per = plan(block(Move.BULGARIAN_SQUAT, 3, 2, LadderId.SQUAT), block(Move.SHOULDER_TAP, 4, 1, LadderId.CORE)); val r = WorkoutRun(per, emptyMap(), 1, 0); val c = Coach(r); t = 0f
        println("PER SIDE")
        while (r.summary == null && !r.asking) { if (r.idle) r.resume(); r.tick(1 / 60f); t += 1 / 60f; c.listen()?.let { println("%6.1f  %-14s %-9s %s".format(t, r.step::class.simpleName, it.tone ?: "", it.say ?: "")) } }
    }

    @Test fun `ending early writes what was counted and can be undone`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.elapsed >= 5 * 3.6f + 1f }; assertEquals(6, run.moment(set).rep)
        run.press(run::endHere); assertEquals(5, run.repsOf(set)); assertTrue(run.step is Step.Rest); assertTrue(run.canGoBack)
        run.goBack(); assertEquals(set, run.step); assertEquals(6, run.moment(set).rep); assertEquals(Phase.READY, run.moment(set).phase)
        run.go(LEAD_IN_FROM_PHONE + 0.1f); assertEquals(Phase.GOING, run.moment(set).phase); assertEquals(6, run.moment(set).rep)
        run.until { run.moment(set).rep == 8 }; run.press(run::endHere); assertEquals("the last one counts", 8, run.repsOf(set)); assertFalse(run.canGoBack)
        // Tapped again and again nothing is skipped by accident.
        val rest = run.index; run.press(run::startNow); assertEquals(rest, run.index)
    }

    @Test fun `grace is part of the rest and a rest keeps ten seconds`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2), block(Move.PRONE_W, 8, 1, LadderId.ROW)), emptyMap(), 1, 0)
        run.until { run.step is Step.Rest }; assertEquals(GRACE, run.elapsed, 0.1f)
        run.until { run.step is Step.Rate }; val asked = run.elapsed; assertEquals(GRACE, asked, 0.1f)
        run.go(12f); run.rate(Rating.RIGHT); assertTrue(run.step is Step.Rest); assertEquals(17f, run.elapsed, 0.2f)
        run.startNow(); assertEquals(-LEAD_IN_FROM_PHONE, run.elapsed, 0f)
        run.startNow(); assertEquals(0f, run.elapsed, 0f)
    }

    @Test fun `a pause goes back to the start of the repetition`() {
        val run = WorkoutRun(plan(block(Move.SPLIT_SQUAT, 6, 1, LadderId.SQUAT)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.moment(set).let { it.secondSide && it.rep == 3 } }; run.go(1f)
        run.paused = true; run.go(100f); run.resume()
        assertEquals(Phase.READY, run.moment(set).phase); run.go(LEAD_IN_FROM_PHONE + 0.1f)
        run.moment(set).let { assertEquals(Phase.GOING, it.phase); assertTrue(it.secondSide); assertEquals(3, it.rep) }
    }

    @Test fun `the left side stopped early is what counts`() {
        val run = WorkoutRun(plan(block(Move.SPLIT_SQUAT, 6, 1, LadderId.SQUAT)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.paced(set) == 3 }; run.press(run::turnNow); assertEquals(Phase.TURN, run.moment(set).phase)
        run.until { run.step is Step.Rate }; assertEquals(3, run.repsOf(set))
    }

    @Test fun `a painful move is left out and offers the easier one`() {
        val state = LadderState(LadderId.PUSH, 3, 8)
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 3), block(Move.PRONE_W, 8, 3, LadderId.ROW)), mapOf(LadderId.PUSH to state), 1, 0)
        run.until { run.paced(run.step as Step.Work) == 4 }; run.dropMove(); assertTrue(run.step is Step.Rest)
        val seen = mutableListOf<Step>(run.step)
        while (run.summary == null && !run.asking) { val i = run.index; run.go(0.5f); if (run.index != i) seen += run.step }
        assertEquals(listOf(Step.Work(1, 1), Step.Work(1, 2), Step.Work(1, 3)), seen.filterIsInstance<Step.Work>())
        assertEquals("one rest between sets", 3, seen.count { it is Step.Rest })
        assertEquals(listOf(1), run.unanswered.toList()); run.closeQuestions()
        val log = run.summary!!.session.sets.first(); assertEquals(listOf(4), log.reps); assertEquals(Rating.PAIN, log.rating)
        assertEquals(Offer.DOWN, run.summary!!.offers.single().offer)
    }

    @Test fun `an interrupted workout goes on where it was`() {
        val states = startingLadders(5, null, true).associateBy { it.ladder }
        val run = WorkoutRun(buildPlan(SessionType.FULL, states, 0, null, false), states, 9, 77)
        run.until { run.step is Step.Rate }; run.rate(Rating.EASY); run.until { run.step is Step.Work }
        val text = Json.encodeToString(run.save(5)); println("saved ${text.length} bytes")
        val again = WorkoutRun.from(Json.decodeFromString(text), states)
        assertTrue(again.paused); assertEquals(run.step, again.step); assertEquals(run.logs(), again.logs()); assertEquals(run.draft(), again.draft())
        again.resume(); again.until { if (again.idle) again.resume(); again.asking }; again.closeQuestions(); assertEquals(SessionType.FULL, again.summary!!.session.type)
    }

    @Test fun `no plank is held longer than 30 seconds`() {
        for (rung in LadderId.CORE.rungs.filter { it.move == Move.PLANK || it.move == Move.SHOULDER_TAP }) assertTrue(Block(LadderId.CORE, rung.move, rung.top, 1).setSeconds() <= 30f)
    }

    @Test fun `nobody there stops the workout and nothing is made up`() {
        val states = startingLadders(5, null, true).associateBy { it.ladder }
        val run = WorkoutRun(buildPlan(SessionType.FULL, states, 8, null, false), states, 1, 0); val coach = Coach(run); val said = mutableListOf<String>()
        run.until { coach.listen()?.say?.let { said += it }; run.idle }; coach.listen()?.say?.let { said += it }
        assertEquals("아직 하고 있나요? 화면을 한 번 눌러 주세요.", said.last()); assertEquals(listOf(0, 1), run.unanswered.toList())
        run.go(1000f); assertTrue(run.paused)
        run.resume(); run.until { run.asking || run.idle.also { if (it) run.resume() } && false }
        for (b in run.unanswered.toList()) run.notDone(b)
        assertEquals(SessionType.LIGHT, run.summary!!.session.type); assertTrue(run.summary!!.session.sets.isEmpty()); assertTrue(run.summary!!.ladders.isEmpty())
    }

    @Test fun `the questions at the end can be tapped, once each`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 1), block(Move.PRONE_W, 8, 1, LadderId.ROW)), emptyMap(), 1, 0)
        run.until { run.asking }; run.press { run.rateLate(0, Rating.EASY) }; assertEquals(listOf(0, 1), run.unanswered.toList())
        run.go(0.5f); run.press { run.rateLate(0, Rating.EASY) }; run.press { run.rateLate(1, Rating.EASY) }; assertEquals("half of a double tap", listOf(1), run.unanswered.toList())
        run.go(0.5f); run.press { run.rateLate(1, Rating.HARD) }; assertEquals(listOf(Rating.EASY, Rating.HARD), run.summary!!.session.sets.map { it.rating })
    }

    @Test fun `the breath on the screen goes the way the words say`() {
        for (move in Move.entries.filter { it.unit != RepUnit.SECONDS }) {
            var before = poseAt(move, 0.01f); var t = 0.01f
            while (t < 3 * secondsPerRep(move)) {
                t += 0.05f; val now = poseAt(move, t)
                val a = now.air; val b = before.air
                if (now.cue == before.cue && a != null && b != null) {
                    if ("내쉬" in now.cue) assertTrue("$move ${now.cue} $t", a <= b + 0.001f)
                    if ("들이쉬" in now.cue) assertTrue("$move ${now.cue} $t", a >= b - 0.001f)
                }
                before = now
            }
        }
    }

    @Test fun `a pause in the middle takes no repetition away`() {
        for (move in Move.entries.filter { it.unit == RepUnit.REP }) for (rep in 2..8) {
            val run = WorkoutRun(plan(block(move, 10, 1)), emptyMap(), 1, 0); val set = run.step as Step.Work
            run.until { run.moment(set).let { it.phase == Phase.GOING && it.rep == rep } }
            run.paused = true; run.resume(); assertEquals("$move", rep - 1, run.counted(set))
        }
    }

    @Test fun `leaving the app`() {
        fun fresh() = WorkoutRun(plan(block(Move.PUSHUP, 8, 2), block(Move.PRONE_W, 8, 1, LadderId.ROW)), emptyMap(), 1, 0)
        val short = fresh(); short.until { short.step is Step.Rest }
        short.leave(1_000); assertTrue(short.paused); short.comeBack(21_000); assertFalse(short.paused); assertEquals(GRACE + 20f, short.elapsed, 0.2f)
        short.leave(30_000); short.comeBack(330_000); assertEquals("ten seconds are always left", REST_SECONDS - GET_READY, short.elapsed, 0.2f)
        val long = fresh(); long.until { long.step is Step.Rest }; long.leave(1_000); long.comeBack(20 * 60_000L); assertTrue(long.paused)
        val set = fresh(); set.leave(1_000); set.comeBack(5_000); assertTrue("a set never goes on alone", set.paused)
        val own = fresh(); own.until { own.step is Step.Rest }; own.paused = true; own.leave(1_000); own.comeBack(5_000); assertTrue("paused by the user", own.paused)
        val late = fresh(); late.until { late.asking }; late.leave(1_000); assertFalse(late.paused); late.comeBack(9_000); late.go(0.5f)
        late.press { late.rateLate(0, Rating.EASY) }; assertEquals("answers still work after coming back", listOf(1), late.unanswered.toList())
    }

    @Test fun `the questions at the end survive as well`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 1), block(Move.PRONE_W, 8, 1, LadderId.ROW)), emptyMap(), 1, 0)
        run.until { run.asking }
        val saved = SavedRun.read(Json.encodeToString(run.save(5)))!!; val again = WorkoutRun.from(saved, emptyMap())
        assertTrue(again.asking); assertFalse(again.paused); assertEquals(listOf(0, 1), again.unanswered.toList())
        assertTrue(saved.recent(5 + GO_ON_WITHIN - 1)); assertFalse(saved.recent(5 + GO_ON_WITHIN)); assertNull(SavedRun.read("{\"something\":1}"))
    }

    @Test fun `leaving a movement out can be undone`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2), block(Move.PRONE_W, 8, 1, LadderId.ROW)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.paced(set) == 4 }; run.dropMove(); assertTrue(run.canGoBack); assertEquals(Rating.PAIN, run.log(0)!!.rating)
        run.goBack(); assertEquals(set, run.step); assertEquals(5, run.moment(set).rep); assertNull(run.log(0)); assertTrue(Step.Work(0, 2) in run.ahead())
    }

    @Test fun `what was written down can be put right after the end`() {
        val push = LadderState(LadderId.PUSH, 3, 8); val row = LadderState(LadderId.ROW, 0, 8)
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2), block(Move.PRONE_W, 8, 1, LadderId.ROW)), mapOf(LadderId.PUSH to push, LadderId.ROW to row), 1, 0)
        run.until { run.asking }; run.closeQuestions(); assertEquals("no answer, no change", listOf(push, row), run.ladders())
        run.correct(0, listOf(8, 8), Rating.EASY); assertEquals(10, run.ladders()[0].target); assertEquals(SessionType.FULL, run.summary!!.session.type)
        run.correct(0, listOf(3, 2), Rating.HARD); assertEquals(Offer.DOWN, run.summary!!.offers.single().offer); assertEquals(3, run.ladders()[0].level)
        run.answers[LadderId.PUSH] = true; assertEquals(2, run.ladders()[0].level); run.answers[LadderId.PUSH] = false; assertEquals(3, run.ladders()[0].level)
        run.correct(0, emptyList(), Rating.HARD); assertEquals(listOf(Move.PRONE_W), run.summary!!.session.sets.map { it.move }); assertEquals("as if it had not been in the plan", push, run.ladders()[0])
        run.correct(1, emptyList(), null); assertEquals(SessionType.LIGHT, run.summary!!.session.type)
    }

    @Test fun lengths() {
        for (level in 0..4) for (sessions in listOf(0, 1, 8, 9)) {
            val top = LadderId.entries.associateWith { id -> val l = level.coerceAtMost(id.rungs.lastIndex); LadderState(id, l, id.rungs[l].top) }
            val low = LadderId.entries.associateWith { id -> val l = level.coerceAtMost(id.rungs.lastIndex); LadderState(id, l, id.rungs[l].start) }
            println("level $level sessions $sessions full ${buildPlan(SessionType.FULL, low, sessions, 2, false).minutes()}..${buildPlan(SessionType.FULL, top, sessions, 2, false).minutes()} short ${buildPlan(SessionType.SHORT, low, sessions, 2, false).minutes()}..${buildPlan(SessionType.SHORT, top, sessions, 2, false).minutes()}")
        }
    }
}
