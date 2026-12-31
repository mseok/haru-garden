package dev.mseok.harugarden

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Garden
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Looking back and putting right: the day sheet, the history tab and the page of one habit, used like a finger would. */
class DaysTest : Screen() {
    private val now get() = model.today.value
    private val day get() = (model.look as? Look.Day)?.day
    /** What the screens show. Reading the store from here would wait for a copy that itself waits for this thread. */
    private val shown: Garden get() {
        if (model.garden.value == null) until("the garden is read") { model.garden.value != null }
        return model.garden.value!!
    }
    private fun entry(habit: Long, day: Long) = shown.entry(habit, day)
    /** The sheet is the last window; what lies under it says many of the same words. */
    private fun inSheet(label: String) = ((hasText(label, substring = true) or hasContentDescription(label, substring = true)) and hasClickAction() and hasAnyAncestor(isDialog())).let { match ->
        rule.waitUntil("\"$label\" in the sheet", 5_000) { rule.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(match).onLast()
    }
    private fun until(what: String, done: () -> Boolean) = rule.waitUntil(what, 5_000, done)
    private fun show(change: AppModel.() -> Unit) { rule.runOnUiThread { model.change() }; rule.waitForIdle() }

    @Test fun aDayIsPutRightInItsSheet() {
        tap("1월 1일 금요일") // Under the front row of the garden.
        waitFor("우산이 지켜준 날")
        rule.onNode(hasText("운동은 끝내면 저절로 적혀요", substring = true)).assertHasNoClickAction()
        inSheet("Anki").performClick()
        until("Anki is written") { entry(2, now - 1) != null }
        assertEquals("nobody said when", 0, entry(2, now - 1)!!.at)
        waitFor("정원을 돌본 날")
        inSheet("되돌리기").performClick()
        until("and taken back") { entry(2, now - 1) == null }
        // Five days earlier only the walk is missing, and the flower opens in the sheet itself.
        repeat(5) { inSheet("전날").performClick(); rule.waitForIdle() }
        until("the pages have turned") { day == now - 6 }
        assertFalse(shown.bloomByDay[now - 6]!!.open)
        inSheet("10분 걷기").performClick()
        until("the flower opens") { shown.bloomByDay[now - 6]!!.open }
        waitFor("만난 날")
        shot("day-put-right")
    }

    @Test fun aSwipeTurnsToTheNextDayAndAnOldDayIsOnlyRead() {
        show { look = Look.Day(now - 8) }
        waitFor("볼 수만 있어요")
        rule.onAllNodes(hasText("혈압약") and hasAnyAncestor(isDialog())).onLast().assertHasNoClickAction()
        rule.onAllNodes(isToggleable() and hasAnyAncestor(isDialog())).assertCountEquals(0)
        rule.onNode(hasText("볼 수만 있어요", substring = true)).performTouchInput { swipeLeft() }
        until("a day later") { day == now - 7 }
        assertTrue(rule.onAllNodes(isToggleable() and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty())
        show { look = Look.Day(now + 1) }
        waitFor("아직 오지 않은 날이에요")
        rule.onAllNodes(isToggleable() and hasAnyAncestor(isDialog())).assertCountEquals(0)
    }

    @Test fun aDoseIsCorrectedAndGivenBackWithItsTime() {
        show { look = Look.Day(now - 2) }
        val before = entry(1, now - 2)
        inSheet("고치기").performClick()
        inSheet("잘못 적었어요").performClick()
        inSheet("안 먹었어요").performClick()
        until("corrected") { entry(1, now - 2)?.dose == Dose.NOT_TAKEN }
        waitFor("안 먹은 것으로 적었어요")
        inSheet("되돌리기").performClick()
        until("the same dose is back") { entry(1, now - 2) == before }
    }

    @Test fun aPieceOfThePatchworkOpensItsDay() {
        show { tab = Tab.HISTORY }
        val patches = hasContentDescription("꽃 조각보", substring = true)
        // Thirteen weeks: the piece of 28 December is the first one in the last column.
        rule.onNode(patches).performTouchInput { click(Offset(width * 12.5f / 13, height * 0.5f / 7)) }
        until("Monday is open") { day == now - 5 }
        show { look = null }
        rule.onNode(patches).assert(SemanticsMatcher("starts today") { "1월 2일 토요일" in it.config[SemanticsProperties.StateDescription] })
        rule.onNode(patches).performSemanticsAction(SemanticsActions.SetProgress) { it(12f * 7 + 5 - 3) }
        rule.onNode(patches).assert(SemanticsMatcher("and steps back") { "12월 30일 수요일, 백년초를 만난 날" in it.config[SemanticsProperties.StateDescription] })
        rule.onNode(patches).performSemanticsAction(SemanticsActions.OnClick)
        until("Wednesday is open") { day == now - 3 }
    }

    @Test fun theCalendarOfAHabit() {
        show { tab = Tab.HISTORY }
        tap("최근 4주 20번")
        assertEquals(Page.Detail(4), model.pages.last())
        tap("1월 1일 금요일"); waitFor("어제, 1월 1일 금요일")
        tap("했다면 눌러 주세요"); until("the walk is written") { entry(4, now - 1) != null }
        tap("이전 달"); waitFor("2026년 12월")
        tap("12월 17일"); waitFor("18:05에 했어요")
        shot("habit-month")
        tap("그날 모두 보기"); until("the whole day is open") { day == now - 16 }
    }

    @Test fun aStoppedHabitStartsAgainAndCanBeStoppedAgain() {
        runBlocking { store.save(store.habit(4)!!.copy(archived = now - 3)) }
        until("it is stopped") { shown.habits.first { it.id == 4L }.archived != null }
        val stopped = shown.habits.first { it.id == 4L }
        show { open(Page.Detail(4)) }
        tap("다시 시작"); until("it runs") { shown.habits.first { it.id == 4L }.archived == null }
        tap("되돌리기"); until("as it was") { shown.habits.first { it.id == 4L } == stopped }
    }
}
