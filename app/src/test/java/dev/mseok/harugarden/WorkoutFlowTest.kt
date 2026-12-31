package dev.mseok.harugarden

import android.content.Intent
import androidx.compose.ui.test.*
import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.system.Reminders
import dev.mseok.harugarden.workout.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private val MONDAY = java.time.LocalDateTime.of(2027, 1, 4, 19, 0)

class WorkoutFlowTest : WorkoutPages(now = MONDAY) {
    private fun ways() = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { n -> n.config.firstOrNull { it.key == androidx.compose.ui.semantics.SemanticsActions.OnClick }?.let { (it.value as androidx.compose.ui.semantics.AccessibilityAction<*>).label } }

    private fun toTheEnd() { rule.runOnUiThread { val r = run; while (!r.asking) { if (r.idle) r.resume(); r.tick(0.1f) } }; settle(); assertTrue(run.asking) }

    /** The user did "가볍게" (or was called away after the warm-up) and wants the real workout in the evening. */
    @Test fun aLightDayLeavesAWayToTheStrengthWorkout() {
        runBlocking { store.finish(Session(day = model.today.value, at = clock.millis() - 8 * 3_600_000, minutes = 3, type = SessionType.LIGHT, sets = emptyList()), emptyList()) }
        rule.waitUntil(5_000) { model.garden.value!!.entry(3, today) != null }
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performTouchInput { swipeUp() }; rule.waitForIdle()
        tap("오늘의 운동"); rule.waitForIdle()
        val before = model.pages.toList()
        assertTrue("no way to the workout", before.contains(Page.Workout) || "운동 열기" in ways())
    }

    @Test fun twoPages() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        press("여기까지"); press("딱 좋았어요")
        rule.runOnUiThread { model.goHome(); model.wanted.value = Wanted(3, today, false) }; settle()
        press("멈춤"); press("오늘은 여기까지"); settle(150)
        press("정원으로"); settle(80)
        assertTrue("one tap closes the summary", model.pages.isEmpty())
    }

    @Test fun aRestoredBackupKeepsTheSymptomLock() {
        val backup = runBlocking { store.export() }
        runBlocking { store.setPref(Prefs.STOPPED_FOR_SYMPTOM, "$today") }
        rule.waitUntil(5_000) { model.garden.value!!.stoppedOn != null }
        runBlocking { store.import(backup) }; assertEquals(today, garden.stoppedOn)
        runBlocking { store.import(backup, undo = true) }; assertNull("taking back a restore brings everything back as it was", garden.stoppedOn)
    }

    @Test fun aSymptomAfterTheLastSetHasAPlace() {
        open(); tap("짧게"); start(); toTheEnd()
        shot("rv-late")
        press("딱 좋았어요"); press("딱 좋았어요"); press("딱 좋았어요"); until("the summary") { run.summary != null }; settle(150)
        assertTrue(sees("몸에 이상")); val n = garden.sessions.size
        press("몸에 이상이 있어요"); settle(80); assertTrue(sees("119")); assertEquals(today, garden.stoppedOn); assertEquals(n, garden.sessions.size)
    }
    /** The symptom button of the questions appears where "넘어가기" was a moment ago. */
    @Test fun aDoubleTapOnTheLastSkipIsNoSymptom() {
        open(); tap("짧게"); start()
        rule.runOnUiThread { val r = run; while (r.ahead().any { it !is Step.Rate } || r.step !is Step.Hold) { if (r.idle) r.resume(); r.tick(0.1f) } }; settle()
        val skip = find("넘어가기").fetchSemanticsNode().boundsInRoot
        for (at in listOf(skip.center, androidx.compose.ui.geometry.Offset(skip.right - skip.width / 5, skip.bottom - skip.height / 4))) {
            rule.onRoot().performTouchInput { click(at) }; repeat(8) { frame() }
        }
        settle(); assertTrue(run.asking); assertNull(garden.stoppedOn); assertFalse(sees("119"))
    }
    /** A workout that waits in the background must not keep a tapped notification from showing Today. */
    @Test fun aPausedWorkoutDoesNotHoldTheAppUp() {
        open(); tap("짧게"); start(); rule.runOnUiThread { model.close(); model.tab = Tab.HISTORY; model.open(Page.Settings); run.paused = true; model.goHome() }; settle()
        assertEquals(Tab.TODAY, model.tab); assertTrue(model.pages.isEmpty())
    }
    @Test fun aSymptomDuringTheQuestions() {
        open(); tap("짧게"); start(); toTheEnd(); press("몸에 이상이 있어요"); settle(80)
        assertTrue(sees("119")); assertEquals(today, garden.stoppedOn); assertEquals(3, garden.sessions.last().sets.size)
    }

    @Test fun fullButNotAnswered() {
        open(); start(); toTheEnd()
        leave(); at(MONDAY.plusHours(3)); comeBack(); settle(80)
        val s = garden.sessions.last()
        assertEquals(SessionType.FULL, s.type)
    }


    /** The phone turns dark at sunset, in the middle of a set, during the questions and on the summary. */
    @Test fun aNewWindowChangesNothing() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        val before = run; val n = garden.sessions.size
        rule.activityRule.scenario.recreate(); settle()
        assertFalse(run.paused)
        toTheEnd(); rule.activityRule.scenario.recreate(); settle(); assertTrue(run.asking)
        repeat(3) { press("딱 좋았어요") }; until("the summary") { run.summary != null }; settle(100); val ladders = garden.ladders.toSet()
        rule.activityRule.scenario.recreate(); settle(100); assertTrue(sees("수고했어요"))
        assertEquals(n + 1, garden.sessions.size)
        press("정원으로"); settle(80); assertTrue(model.pages.isEmpty())
    }

    /** "오늘은 여기까지" lies right under "이 동작이 아파요". */
    @Test fun aStrayTapOnStopCanBeTakenBack() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        val index = run.index; press("멈춤"); press("오늘은 여기까지"); settle(60)
        val n = garden.sessions.size
        press("정원으로"); settle(60); press("되돌리기"); settle(60); assertEquals("the page is there again", listOf(Page.Workout), model.pages.toList())
        assertEquals(index, run.index); assertNull(run.summary); assertTrue(run.paused)
        press("이어하기"); toTheEnd(); repeat(3) { press("딱 좋았어요") }; until("the summary") { run.summary != null }; settle(100)
        assertEquals(n, garden.sessions.size); assertEquals(3, garden.sessions.last().sets.size)
    }
}
