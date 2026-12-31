package dev.mseok.harugarden

import dev.mseok.harugarden.data.LadderState
import dev.mseok.harugarden.workout.*
import org.junit.Assert.*
import org.junit.Test

/** What is kept and said when a workout does not go straight from its first to its last minute. */
class RunTest {
    private fun block(move: Move, target: Int, sets: Int, ladder: LadderId = LadderId.PUSH) = Block(ladder, move, target, sets)
    private fun plan(vararg blocks: Block, warmup: List<Timed> = emptyList(), cooldown: List<Timed> = emptyList()) = Plan(SessionType.FULL, warmup, blocks.toList(), cooldown)
    private fun WorkoutRun.until(max: Float = 5000f, stop: () -> Boolean) { var t = 0f; while (!stop() && t < max) { if (idle) resume(); tick(0.05f); t += 0.05f }; assertTrue("never happened", stop()) }

    @Test fun `a finished full workout whose questions stay open is kept as full`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2), block(Move.PRONE_W, 8, 2, LadderId.ROW)), emptyMap(), 1, 0)
        run.until { run.asking }
        assertEquals(SessionType.FULL, run.draft()!!.type)
    }
    @Test fun `closing the questions from the go-on page keeps it full`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 2)), emptyMap(), 1, 0); run.until { run.asking }
        val again = WorkoutRun.from(run.save(5), emptyMap()); again.stop(false)
        assertEquals(SessionType.FULL, again.summary!!.session.type)
    }
    @Test fun `the voice does not begin with the warm-up when the end goes on`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 8, 1), warmup = listOf(Timed(Move.MARCH, 40)), cooldown = listOf(Timed(Move.SLOW_WALK, 90))), emptyMap(), 1, 0)
        run.until { run.step.let { it is Step.Hold && !it.warmup } }
        val again = WorkoutRun.from(run.save(5), emptyMap()); again.coach.listen(); again.resume()
        val said = again.coach.listen()?.say
        assertFalse(said!!, "몸풀기" in said)
    }
    @Test fun `the set that was going on when the app was closed`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 12, 2)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.paced(set) == 9 }; run.leave(1000)
        assertEquals(listOf(9), run.draft()!!.sets.single().reps)
        run.stop(false); assertEquals(listOf(9), run.summary!!.session.sets.single().reps)
    }
    @Test fun `a slow way down from the bar leaves time to climb the chair again`() {
        var up = 0f; var t = 0.01f; while (t < secondsPerRep(Move.NEGATIVE_PULLUP)) { if ("의자" in poseAt(Move.NEGATIVE_PULLUP, t).cue) up += 0.01f; t += 0.01f }
        assertTrue("$up s", up > 4f)
    }
    @Test fun `dropping before a single repetition`() {
        val run = WorkoutRun(plan(block(Move.PUSHUP, 12, 2), block(Move.PRONE_W, 8, 2, LadderId.ROW)), mapOf(LadderId.PUSH to LadderState(LadderId.PUSH, 3, 12)), 1, 0)
        run.dropMove(); run.stop(false)
        val ended = run.summary!!; assertEquals(listOf(0), ended.session.sets.single().reps); assertEquals(Offer.DOWN, ended.offers.single().offer)
    }
    @Test fun `leaving in the cool-down keeps full`() {
        val states = startingLadders(5, null, true).associateBy { it.ladder }
        val run = WorkoutRun(buildPlan(SessionType.FULL, states, 8, null, false), states, 1, 0)
        run.until { run.step.let { it is Step.Hold && !it.warmup } }; run.stop(false); assertEquals(SessionType.FULL, run.summary!!.session.type)
    }

    @Test fun `after a pause on the right side the words are about the right side`() {
        val run = WorkoutRun(plan(block(Move.BULGARIAN_SQUAT, 8, 1, LadderId.SQUAT)), emptyMap(), 1, 0); val set = run.step as Step.Work
        run.until { run.coach.listen(); run.moment(set).let { it.secondSide && it.phase == Phase.GOING && it.rep == 3 } }
        run.paused = true; run.coach.listen(); run.resume(); val said = run.coach.listen()?.say
        assertFalse(said!!, "왼발로 서고" in said)
    }
    @Test fun `pain in an eased session does not offer the painful movement`() {
        val states = mapOf(LadderId.PUSH to LadderState(LadderId.PUSH, 3, 8)); val made = buildPlan(SessionType.SHORT, states, 8, 15, false)
        val run = WorkoutRun(Plan(SessionType.SHORT, emptyList(), made.blocks.take(1), emptyList()), states, 1, 0)
        run.endSet(); run.rate(Rating.PAIN); val offer = run.summary!!.offers.single(); val next = accept(offer.state, offer.offer)
        assertNotEquals(made.blocks[0].move, next.ladder.rungs[next.level].move)
    }
}
