package dev.mseok.harugarden

import dev.mseok.harugarden.data.LadderState
import dev.mseok.harugarden.workout.*
import org.junit.Assert.*
import org.junit.Test

class WorkoutTest {
    private val pushup = LadderState(LadderId.PUSH, 3, 8)
    private fun log(rating: Rating?, vararg reps: Int, target: Int = 8) = SetLog(LadderId.PUSH, Move.PUSHUP, target, reps.toList(), rating)

    @Test fun `easy adds two and just right adds one`() {
        assertEquals(10, progress(pushup, log(Rating.EASY, 8, 8)).next.target)
        assertEquals(9, progress(pushup, log(Rating.RIGHT, 8, 8)).next.target)
        assertEquals(12, progress(pushup.copy(target = 11), log(Rating.EASY, 11, 11, target = 11)).next.target)
    }

    @Test fun `two easy sessions at the top earn an offer and nothing moves by itself`() {
        val top = pushup.copy(target = 12)
        val first = progress(top, log(Rating.EASY, 12, 12, target = 12)); assertNull(first.offer)
        val second = progress(first.next, log(Rating.EASY, 12, 12, target = 12))
        assertEquals(Offer.UP, second.offer); assertEquals(3, second.next.level)
        val up = accept(second.next, Offer.UP); assertEquals(4, up.level); assertEquals(5, up.target); assertEquals(0, up.easyAtTop)
        val between = progress(first.next, log(Rating.RIGHT, 12, 12, target = 12)); assertEquals(0, between.next.easyAtTop)
    }

    @Test fun `there is nothing above the last step or below the first`() {
        val last = LadderState(LadderId.PUSH, 4, 12, easyAtTop = 5)
        assertNull(progress(last, SetLog(LadderId.PUSH, Move.DIAMOND_PUSHUP, 12, listOf(12), Rating.EASY)).offer)
        val first = LadderState(LadderId.PUSH, 0, 8, hardInRow = 1)
        val p = progress(first, SetLog(LadderId.PUSH, Move.WALL_PUSHUP, 8, listOf(3), Rating.HARD)); assertNull(p.offer); assertEquals(8, p.next.target)
    }

    @Test fun `hard once repeats, hard twice or far below offers an easier move`() {
        val once = progress(pushup, log(Rating.HARD, 8, 7)); assertNull(once.offer); assertEquals(8, once.next.target)
        assertEquals(Offer.DOWN, progress(once.next, log(Rating.HARD, 8, 7)).offer)
        assertEquals(Offer.DOWN, progress(pushup, log(Rating.HARD, 2)).offer)
        assertEquals("missing the target counts as hard whatever was tapped", 1, progress(pushup, log(Rating.EASY, 8, 6)).next.hardInRow)
        assertEquals(Offer.DOWN, progress(pushup, log(Rating.PAIN, 8, 8)).offer)
    }

    @Test fun `gaps make the session smaller`() {
        val states = mapOf(LadderId.PUSH to pushup)
        fun first(gap: Long?) = buildPlan(SessionType.FULL, states, 8, gap, false).blocks[0]
        assertEquals(3, first(2).sets); assertEquals(3, first(null).sets); assertEquals(2, first(7).sets); assertEquals(Move.PUSHUP, first(13).move)
        assertEquals(Move.CHAIR_PUSHUP, first(14).move)
    }

    @Test fun `every level gives a session of sensible length`() {
        for (level in 0..4) for (sessions in 0..7) for (bar in listOf(true, false)) {
            val states = LadderId.entries.associateWith { id -> val l = level.coerceAtMost(id.rungs.lastIndex); LadderState(id, l, id.rungs[l].top) }
            val full = buildPlan(SessionType.FULL, states, sessions, 2, bar); val short = buildPlan(SessionType.SHORT, states, sessions, 2, bar)
            assertTrue("full ${full.minutes()}", full.minutes() in 12..36); assertTrue("short ${short.minutes()}", short.minutes() in 3..9)
            assertEquals(4, full.blocks.size); assertTrue(full.cooldown.isNotEmpty() && short.cooldown.isNotEmpty())
        }
        println("light ${buildPlan(SessionType.LIGHT, emptyMap(), 0, null, false).minutes()}")
    }

    @Test fun `a whole session runs through and is saved with ratings`() {
        val states = startingLadders(12, null, true).associateBy { it.ladder }
        val plan = buildPlan(SessionType.FULL, states, 0, null, false)
        val run = WorkoutRun(plan, states, 100, 0)
        var guard = 0
        while (run.summary == null && guard++ < 100_000) {
            when (run.step) {
                is Step.Work -> { repeat(300) { run.tick(0.1f) }; run.endSet() }
                is Step.Rate -> run.rate(Rating.EASY)
                else -> run.tick(0.5f)
            }
        }
        val summary = run.summary!!
        assertEquals(SessionType.FULL, summary.session.type); assertEquals(4, summary.session.sets.size)
        assertTrue(summary.session.sets.all { it.reps.size == 2 && it.rating == Rating.EASY }); assertEquals(4, summary.ladders.size)
        assertEquals(plan.blocks.sumOf { it.sets }, run.steps.count { it is Step.Work }); assertEquals(4, run.steps.count { it is Step.Rate })
    }

    @Test fun `a one-sided set moves to the other side before it ends`() {
        for (move in Move.entries.filter { it.unit == RepUnit.PER_SIDE }) for (target in 1..12) {
            val plan = Plan(SessionType.FULL, emptyList(), listOf(Block(LadderId.CORE, move, target, 1)), emptyList())
            val run = WorkoutRun(plan, emptyMap(), 100, 0); val set = run.step as Step.Work
            assertTrue(run.onFirstSide(set))
            run.otherSide()
            assertFalse(run.onFirstSide(set)); assertEquals(target, run.paced(set)); assertEquals(set, run.step)
            run.tick(target * secondsPerRep(move)); assertEquals(target * 2, run.paced(set))
        }
    }

    @Test fun `stopping keeps what was done`() {
        val states = startingLadders(0, null, false).associateBy { it.ladder }
        val run = WorkoutRun(buildPlan(SessionType.FULL, states, 0, null, false), states, 100, 0)
        assertFalse(run.hasWork)
        while (run.step !is Step.Work) run.next()
        run.endSet(); val rest = run.step as Step.Rest; run.adjust(rest.after, -3); run.stop(false)
        assertEquals(SessionType.SHORT, run.summary!!.session.type); assertEquals(listOf(5), run.summary!!.session.sets.single().reps); assertTrue("not rated, so nothing changes", run.summary!!.ladders.isEmpty())
    }

    @Test fun `a paused session does not move`() {
        val run = WorkoutRun(buildPlan(SessionType.LIGHT, emptyMap(), 0, null, false), emptyMap(), 100, 0)
        run.paused = true; run.tick(500f); assertEquals(0f, run.elapsed)
    }

    @Test fun `poses stay in range and holds are breaths`() {
        for (move in Move.entries) for (i in -10..300) { val p = poseAt(move, i / 10f); assertTrue(p.phase in 0f..1f); assertTrue(p.cue.isNotBlank()) }
        LadderId.entries.flatMap { it.rungs }.forEach { assertTrue(it.start <= it.top) }
        assertTrue("no hold longer than 30 seconds", LadderId.CORE.rungs.filter { it.move.unit == RepUnit.BREATH }.all { it.top * secondsPerRep(it.move) <= 30f })
    }

    @Test fun `starting levels follow the answers`() {
        assertEquals(Move.WALL_PUSHUP, startingLadders(0, null, false).first { it.ladder == LadderId.PUSH }.let { it.ladder.rungs[it.level].move })
        assertEquals(Move.PULLUP, startingLadders(20, 3, true).first { it.ladder == LadderId.BAR }.let { it.ladder.rungs[it.level].move })
        assertTrue(startingLadders(20, null, true).none { it.ladder == LadderId.BAR })
    }

    @Test fun `pain on the first step brings the repetitions down and a hard day does not raise them again`() {
        val first = LadderState(LadderId.PUSH, 0, 8)
        val eased = progress(first, SetLog(LadderId.PUSH, Move.WALL_PUSHUP, 8, listOf(8), Rating.PAIN)).next; assertEquals(5, eased.target)
        assertEquals(5, progress(eased, SetLog(LadderId.PUSH, Move.WALL_PUSHUP, 5, listOf(5), Rating.HARD)).next.target)
    }

    @Test fun `pain in an eased session offers the easier step and ease changes nothing`() {
        for ((rating, offered) in listOf(Rating.PAIN to true, Rating.HARD to true, Rating.EASY to false)) {
            val run = WorkoutRun(Plan(SessionType.FULL, emptyList(), listOf(Block(LadderId.PUSH, Move.CHAIR_PUSHUP, 9, 1)), emptyList()), mapOf(LadderId.PUSH to pushup), 1, 0)
            run.endSet(); run.rate(rating)
            assertEquals(offered, run.summary!!.offers.any { it.offer == Offer.DOWN })
        }
    }

    @Test fun `a draft exists once there is something to keep and never after the end`() {
        val run = WorkoutRun(Plan(SessionType.FULL, emptyList(), listOf(Block(LadderId.PUSH, Move.PUSHUP, 8, 2)), emptyList()), emptyMap(), 1, 5)
        assertNull(run.draft()); run.endSet()
        run.draft()!!.let { assertEquals(SessionType.SHORT, it.type); assertEquals(listOf(8), it.sets.single().reps); assertEquals(5, it.at) }
        run.stop(false); assertNull(run.draft())
    }
}
