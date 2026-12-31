package dev.mseok.harugarden

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.ViewGroup
import androidx.core.view.children
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Store
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.workout.*
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The workout as the user meets it. While it runs, the clock of the screen is moved by hand. */
abstract class WorkoutPages(now: LocalDateTime = DEMO_DAY, prepare: suspend Store.() -> Unit = {}) : Screen(now = now, prepare = prepare) {
    val run get() = model.run!!
    val push get() = garden.ladders.first { it.ladder == LadderId.PUSH }
    val today get() = model.today.value
    fun open(page: Page = Page.Workout) { rule.runOnUiThread { model.open(page) }; rule.waitForIdle() }

    /** Frames and database answers until [done]. */
    fun until(what: String, done: () -> Boolean) {
        repeat(12_000) { if (done()) return; if (hurry) rule.runOnUiThread { repeat(8) { if (!done()) run.tick(0.05f) } }; frame() }
        fail("never happened: $what")
    }
    /** Lets the minutes pass without drawing each of them. */
    var hurry = false
    fun frame() { rule.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idle() }
    fun settle(frames: Int = 40) { repeat(frames) { frame(); Thread.sleep(2) } }
    fun press(label: String) { find(label).performSemanticsAction(SemanticsActions.OnClick); settle() }
    /** From here on the screen only moves when the test says so. */
    fun start() { rule.mainClock.autoAdvance = false; press("몸 괜찮아요") }
    fun moment() = run.moment(run.step as Step.Work)
    fun leave() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); shadowOf(Looper.getMainLooper()).idle() }
    fun comeBack() { rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); settle() }
    /** A picture, and on the way: everything that can be tapped is large enough, says what it is, and is not cut off. */
    fun seen(name: String) {
        shot(name)
        val density = rule.activity.resources.displayMetrics.density
        for (node in rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
            val all = generateSequence(listOf(node)) { level -> level.flatMap { it.children }.ifEmpty { null } }.flatten()
            val words = all.flatMap { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } + it.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { t -> t.text } }.joinToString(" ")
            assertTrue("$name: something has no words ${node.boundsInRoot} ${node.config}", words.isNotBlank())
            val area = node.touchBoundsInRoot
            if (area.isEmpty) continue // Scrolled away.
            val scrolls = generateSequence(node.parent) { it.parent }.any { SemanticsActions.ScrollBy in it.config }
            if (!scrolls) assertTrue("$name: $words is ${area.width / density} x ${area.height / density} dp", area.width >= 47.5f * density && area.height >= 47.5f * density)
        }
    }
    fun dialled(): String? = shadowOf(app as Application).nextStartedActivity?.takeIf { it.action == Intent.ACTION_DIAL }?.dataString
}

class WorkoutScreensTest : WorkoutPages() {
    @Test fun plan() {
        open(); waitFor("준비물"); shot("w-plan")
        tap("몸풀기 네 가지"); shot("w-plan-open")
        tap("짧게"); shot("w-plan-short"); tap("가볍게"); shot("w-plan-light"); tap("제대로")
        tap("낮은 의자 푸시업"); waitFor("자세 영상"); shot("w-move")
    }
    @Test @Config(qualifiers = NIGHT) fun planNight() { open(); shot("w-plan-night"); tap("낮은 의자 푸시업"); shot("w-move-night") }
    @Test @Config(qualifiers = SMALL) fun planSmall() { open(); shot("w-plan-small") }
    @Test @Config(qualifiers = SIDEWAYS) fun planWide() { open(); shot("w-plan-wide"); tap("낮은 의자 푸시업"); shot("w-move-wide") }

    @Test fun ladders() {
        open(Page.Ladders); shot("w-ladders")
        tap("벽 푸시업"); waitFor("이 동작으로 바꾸기"); shot("w-ladder-change")
        tap("이 동작으로 바꾸기"); waitFor("되돌리기"); rule.waitUntil(5_000) { push.level == 0 }
        shot("w-ladder-changed")
        tap("되돌리기"); rule.waitUntil(5_000) { push.level == 2 }
        tap("낮은 의자 푸시업"); waitFor("다음 운동에서"); shot("w-ladder-here")
    }

    /** A short session from the first minute to the garden, with everything the user may do on the way. */
    private fun walk(tag: String) {
        open(); tap("짧게"); start()
        assertNotNull(model.run); seen("$tag-01-warmup"); assertTrue(rule.activity.window.decorView.let { v -> generateSequence(listOf(v)) { l -> l.flatMap { (it as? ViewGroup)?.children?.toList().orEmpty() }.ifEmpty { null } }.flatten().any { it.keepScreenOn } })
        until("the first set") { run.step is Step.Work }; settle(); seen("$tag-02-ready")
        until("counting") { moment().let { it.phase == Phase.GOING && it.rep == 4 } }; seen("$tag-03-going")
        press("멈춤"); assertTrue(run.paused); seen("$tag-04-paused")
        press("이어하기"); assertFalse(run.paused); assertEquals(Phase.READY, moment().phase)
        until("counting again") { moment().phase == Phase.GOING }
        press("여기까지"); assertTrue(run.step is Step.Rate); seen("$tag-05-rate")
        assertEquals("three were done and the fourth was not", 3, run.lastCount())
        press("한 번 더하기"); press("딱 좋았어요"); assertTrue(run.step is Step.Rest); seen("$tag-06-rest")
        until("time to get up") { run.step is Step.Rest && run.elapsed > 51f }; settle(); seen("$tag-07-rest-ready")
        until("the second question") { run.step is Step.Rate }
        until("the second rest") { run.step is Step.Rest }
        until("the end") { run.asking }; settle(); seen("$tag-08-late")
        press("쉬웠어요"); seen("$tag-09-late-2")
        press("쉬웠어요"); until("the summary") { run.summary != null }
        settle(150); seen("$tag-10-summary")
    }

    @Test fun aWholeWorkout() {
        val before = garden.sessions.size
        walk("r")
        fun saved() = garden.sessions.last()
        assertEquals(before + 1, garden.sessions.size); assertEquals(SessionType.SHORT, saved().type)
        assertEquals(listOf(4), saved().sets[0].reps); assertEquals(listOf(Rating.RIGHT, Rating.EASY, Rating.EASY), saved().sets.map { it.rating })
        assertEquals("two easier steps are offered, none is taken", 2, push.level)
        assertNull(garden.prefs[Prefs.WORKOUT_RUN]); assertNull(garden.prefs[Prefs.WORKOUT_DRAFT])
        // Putting the count right changes the saved session and what is offered, not the number of sessions.
        press("낮은 의자 푸시업"); settle(60); shot("r-11-correct")
        repeat(4) { press("1세트 하나 더") }
        assertEquals(listOf(8), run.log(0)!!.reps); settle(60); assertEquals(listOf(8), saved().sets[0].reps); assertEquals(before + 1, garden.sessions.size)
        assertTrue("all eight were done, so nothing easier is offered", run.summary!!.offers.isEmpty()); assertEquals(9, push.target)
        press("이 동작은 안 했어요"); settle(60); assertEquals(2, saved().sets.size); assertEquals("as before the workout", 8, push.target); shot("r-12-left-out")
        press("되돌리기"); settle(60); assertEquals(3, saved().sets.size); assertEquals(9, push.target)
        press("정원으로"); settle(80); assertTrue(model.pages.isEmpty()); assertNull(model.run); shot("r-13-garden")
    }
    @Test @Config(qualifiers = NIGHT) fun aWholeWorkoutAtNight() { hurry = true; walk("rn") }
    @Test @Config(qualifiers = SMALL) fun aWholeWorkoutOnASmallPhone() { hurry = true; walk("rs") }
    @Test @Config(qualifiers = SIDEWAYS) fun aWholeWorkoutSideways() { hurry = true; walk("rw") }

    @Test fun anEasierMoveIsOfferedAndTaken() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        press("여기까지"); press("힘들었어요"); press("멈춤"); press("오늘은 여기까지"); settle(150)
        waitFor("책상 푸시업"); shot("o-1-offer")
        press("좋아요"); settle(60); assertEquals(1, push.level); shot("o-2-taken")
        press("되돌리기"); settle(60); assertEquals(2, push.level)
        press("지금 그대로"); settle(60); assertEquals(2, push.level); assertTrue(sees("그대로 이어갈게요")); shot("o-3-kept")
    }

    @Test fun aPainfulMoveIsLeftOutAndCanComeBack() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        val at = run.index
        press("멈춤"); press("이 동작이 아파요"); settle(); assertTrue(run.step is Step.Rest); shot("x-1-left-out")
        press("잘못 눌렀어요"); assertEquals(at, run.index); assertEquals(3, moment().rep)
    }

    @Test fun aSymptomStopsAndLocks() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        press("멈춤"); press("몸에 이상이 있어요"); settle(80); shot("s-1-symptom")
        assertEquals("$today", garden.prefs[Prefs.STOPPED_FOR_SYMPTOM]); assertEquals("what was done still counts", 1, garden.entry(3, today)!!.level)
        press("119에 전화하기"); assertEquals("tel:119", dialled())
        press("정원으로"); settle(80); assertNull(model.run); rule.mainClock.autoAdvance = true; shot("s-2-garden")
        open(); waitFor("확인받았어요"); shot("s-3-locked"); assertFalse(sees("몸 괜찮아요"))
        tap("119에 전화하기"); assertEquals("tel:119", dialled())
        tap("확인받았어요"); waitFor("되돌리기"); rule.waitUntil(5_000) { garden.stoppedOn == null }; shot("s-4-opened")
        tap("되돌리기"); rule.waitUntil(5_000) { garden.stoppedOn == today }
    }

    @Test fun aRestGoesOnAfterAShortTrip() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        press("여기까지"); press("딱 좋았어요"); val rest = run.step; assertTrue(rest is Step.Rest)
        leave(); assertTrue(run.paused); at(DEMO_DAY.plusSeconds(30)); comeBack()
        assertFalse("the rest went on", run.paused); assertEquals(rest, run.step); assertTrue("${run.elapsed}", run.elapsed > 30f)
        until("the next set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }
        leave(); at(DEMO_DAY.plusSeconds(60)); comeBack(); assertTrue("a set waits", run.paused); shot("g-0-back")
        press("이어하기"); assertEquals(3, moment().rep)
        // Someone who comes back in the evening is not in the middle of a workout any more.
        val before = garden.sessions.size
        leave(); assertNotNull(garden.interrupted()); at(DEMO_DAY.plusHours(5)); comeBack(); settle(80)
        assertNull(model.run); assertEquals(before + 1, garden.sessions.size); assertEquals(1, garden.entry(3, today)!!.level)
    }

    /** The figure and the breath move in every frame, and still nothing is composed again until a number or a word changes. */
    @Test fun aSetIsDrawnAndNotComposed() {
        open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }; settle()
        val composer = Recomposer.runningRecomposers.value.first(); val before = composer.changeCount; val rep = moment().rep
        var frames = 0; while (moment().rep < rep + 2) { frame(); frames++ }
        println("COMPOSED ${composer.changeCount - before} times in $frames frames"); assertTrue(frames > 300)
        assertTrue("${composer.changeCount - before}", composer.changeCount - before <= 14)
    }

    @Test fun aLightDay() {
        open(); tap("가볍게"); start(); shot("l-1"); press("넘어가기"); shot("l-2")
        repeat(20) { if (run.summary == null) { settle(); (run.step as? Step.Hold)?.let { press("넘어가기") } } }
        settle(150); assertEquals(SessionType.LIGHT, garden.sessions.last().type); shot("l-3")
    }
}

/** Android closed the app half an hour ago, in the second of three movements. */
class WorkoutGoOnTest : WorkoutPages(prepare = { leftBehind(30) }) {
    @Test fun goesOnWhereItWas() {
        waitFor("하다 만 운동이 있어요"); shot("g-1-today"); assertFalse("a copy of the garden has no half workouts", "workoutRun" in runBlocking { store.export() })
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("순서와 알림")); shot("g-1-row")
        tap("이어하기"); rule.waitUntil(5_000) { model.pages.lastOrNull() == Page.Workout }; rule.waitForIdle(); shot("g-2-go-on")
        val sessions = garden.sessions.size
        rule.mainClock.autoAdvance = false; press("이어하기"); assertTrue(run.step is Step.Work); assertEquals(Phase.READY, moment().phase); shot("g-3-again")
        assertEquals(listOf(8), run.log(0)!!.reps); assertEquals(sessions, garden.sessions.size)
        press("멈춤"); press("오늘은 여기까지"); settle(100)
        assertEquals(sessions + 1, garden.sessions.size); assertEquals(listOf(8), garden.sessions.last().sets.single().reps); assertNull(garden.prefs[Prefs.WORKOUT_RUN])
    }
    @Test fun canBeClosedAsItIs() {
        val sessions = garden.sessions.size
        open(); waitFor("여기까지로 기록하기"); rule.mainClock.autoAdvance = false; press("여기까지로 기록하기"); settle(100); shot("g-4-closed")
        assertEquals(sessions + 1, garden.sessions.size); assertNotNull(run.summary)
    }
    @Test @Config(qualifiers = SIDEWAYS) fun wide() { open(); waitFor("이어하기"); shot("g-2-wide") }
    @Test @Config(qualifiers = NIGHT) fun night() { open(); waitFor("이어하기"); shot("g-2-night") }
}

/** The same three hours ago. */
class WorkoutTooLateTest : WorkoutPages(prepare = { leftBehind(180) }) {
    @Test fun isSavedByItself() {
        rule.waitUntil(5_000) { garden.entry(3, today) != null }; assertNull(garden.prefs[Prefs.WORKOUT_RUN])
        assertEquals(listOf(8), garden.sessions.last().sets.single().reps); assertEquals(1, garden.entry(3, today)!!.level); shot("g-5-late")
        open(); waitFor("오늘"); assertTrue("the strength work of today is done", sees("오늘 근력 운동은 끝났어요")); shot("g-6-resting")
    }
}

private suspend fun Store.leftBehind(minutes: Long) {
    val now = snapshot(); val states = now.ladders.associateBy { it.ladder }
    val run = WorkoutRun(buildPlan(SessionType.SHORT, states, 17, 3, true), states, today(), clock.millis() - (minutes + 5) * 60_000)
    while (run.step !is Step.Rest) { if (run.step is Step.Rate) run.rate(Rating.RIGHT) else run.tick(0.1f) }
    while (run.step !is Step.Work) run.tick(0.1f)
    keepDraft(run.draft()!!, run.save(clock.millis() - minutes * 60_000))
}

/** Nothing about the workout was asked yet. */
class WorkoutSetupTest : WorkoutPages(prepare = { fresh() }) {
    @Test fun aDoctorAgreed() {
        open(); waitFor("의사가"); shot("q-1-doctor")
        tap("네, 괜찮대요"); waitFor("푸시업은"); shot("q-2-pushups")
        tap("5~11개"); waitFor("철봉"); shot("q-3-bar")
        tap("있어요"); waitFor("풀업은"); shot("q-4-pullups")
        tap("0개"); waitFor("스쿼트 15개"); shot("q-5-squats")
        tap("뒤로"); waitFor("풀업은"); shot("q-6-back"); tap("0개")
        tap("네"); waitFor("몸 괜찮아요"); assertEquals("true", garden.prefs[Prefs.HAS_BAR]); assertEquals(LadderId.entries.toSet(), garden.ladders.map { it.ladder }.toSet()); shot("q-7-plan")
    }
    @Test fun aDoctorWasNotAskedYet() {
        open(); tap("아직 안 물어봤어요"); waitFor("의사 확인 뒤에"); assertTrue(garden.ladders.isEmpty()); shot("q-8-light-only")
        tap("의사가 괜찮다고 했어요"); waitFor("푸시업은"); tap("20개 이상"); waitFor("철봉"); tap("없어요"); waitFor("스쿼트 15개"); shot("q-9-without-bar")
        tap("좀 힘들어요"); waitFor("몸 괜찮아요"); assertEquals("false", garden.prefs[Prefs.HAS_BAR]); assertTrue(garden.ladders.none { it.ladder == LadderId.BAR })
    }
    @Test @Config(qualifiers = SIDEWAYS) fun wide() { open(); tap("네, 괜찮대요"); waitFor("푸시업은"); shot("q-2-wide") }
    @Test @Config(qualifiers = NIGHT) fun night() { open(); tap("네, 괜찮대요"); waitFor("푸시업은"); shot("q-2-night") }
    @Test @Config(qualifiers = SMALL) fun small() { open(); tap("네, 괜찮대요"); waitFor("푸시업은"); shot("q-2-small") }
}

private suspend fun Store.fresh() {
    val demo = Json.parseToJsonElement(Screen::class.java.getResource("/demo.json")!!.readText()).jsonObject
    val prefs = demo.getValue("prefs").jsonArray.filter { it.jsonObject.getValue("name").jsonPrimitive.content !in listOf(Prefs.DOCTOR_OK, Prefs.HAS_BAR) }
    import(JsonObject(demo + mapOf("ladders" to JsonArray(emptyList()), "sessions" to JsonArray(emptyList()), "prefs" to JsonArray(prefs))).toString())
}

/** Letters twice as large as usual. */
class WorkoutLargeTextTest : WorkoutPages(prepare = { RuntimeEnvironment.setFontScale(2f) }) {
    @Test fun pages() {
        open(); seen("t-1-plan"); tap("낮은 의자 푸시업"); waitFor("자세 영상"); seen("t-2-move"); rule.runOnUiThread { model.pages.clear() }
        open(Page.Ladders); seen("t-3-ladders"); tap("벽 푸시업"); seen("t-4-ladder"); rule.runOnUiThread { model.pages.clear() }
        rule.waitForIdle(); open(); tap("짧게"); start()
        until("the first set") { run.step is Step.Work && moment().let { it.phase == Phase.GOING && it.rep == 3 } }; seen("t-5-going")
        press("멈춤"); seen("t-6-paused"); press("이어하기"); until("counting again") { moment().phase == Phase.GOING }
        press("여기까지"); seen("t-7-rate"); press("힘들었어요"); seen("t-8-rest"); press("멈춤"); press("오늘은 여기까지"); settle(150); seen("t-9-summary")
        press("낮은 의자 푸시업"); settle(60); seen("t-A-correct")
    }
    private fun symptom(tag: String) {
        open(); tap("짧게"); start(); until("the first set") { run.step is Step.Work && moment().phase == Phase.GOING }; seen("$tag-going")
        press("멈춤"); seen("$tag-paused"); press("몸에 이상이 있어요"); settle(80); seen("$tag-symptom"); press("정원으로"); settle(80)
        rule.mainClock.autoAdvance = true; open(); waitFor("확인받았어요"); seen("$tag-locked")
    }
    @Test fun symptomUpright() = symptom("tu")
    @Test @Config(qualifiers = "ko-rKR-w740dp-h360dp-land-320dpi") fun symptomSideways() = symptom("tw")
}
