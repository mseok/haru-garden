package dev.mseok.harugarden

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.lifecycle.Lifecycle
import dev.mseok.harugarden.data.*
import java.time.*
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

private val NIGHT_BEFORE = LocalDateTime.of(2027, 1, 2, 23, 0)
private const val SATURDAY = 20_820L

private fun Screen.away(until: LocalDateTime, there: () -> Unit = {}) {
    rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED); at(until); there()
    rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); Thread.sleep(300); rule.waitForIdle()
}
private fun Screen.wait() { Thread.sleep(300); rule.waitForIdle() }

/** The app was left open on Saturday evening and is taken up again on Sunday. */
class OvernightTest : Screen(now = NIGHT_BEFORE) {
    @Test fun theQuestionOfYesterdayIsGone() {
        tap("먹었어요"); waitFor("언제 먹었나요")
        away(LocalDateTime.of(2027, 1, 3, 7, 0)); rule.waitUntil(5_000) { model.today.value == SATURDAY + 1 }; rule.waitForIdle()
        assertNull(model.question); assertNull(garden.entry(1, SATURDAY)); assertNull(garden.entry(1, SATURDAY + 1))
    }
    @Test fun theWidgetAsksForTheNewDay() {
        away(LocalDateTime.of(2027, 1, 3, 9, 45)) {
            val intent = android.content.Intent(app, MainActivity::class.java).putExtra("habit", 1L).putExtra("day", SATURDAY + 1).putExtra("take", true)
            rule.runOnUiThread { MainActivity::class.java.getDeclaredMethod("take", android.content.Intent::class.java).apply { isAccessible = true }.invoke(rule.activity, intent) }
        }
        assertEquals(SATURDAY + 1, model.today.value); assertNotNull(model.question)
    }
}

class MidnightTest : Screen(now = LocalDateTime.of(2027, 1, 2, 23, 50), prepare = { dose(1, SATURDAY, Dose.TAKEN, 1000) }) {
    @Test fun theSmallHoursAreExplainedWhenTheAppIsTakenUpAgain() {
        assertFalse(sees("새벽 4시까지는")); away(LocalDateTime.of(2027, 1, 3, 0, 30))
        assertTrue(sees("새벽 4시까지는")); assertTrue(sees("벌써 먹었어요"))
    }
}

class SmallHoursTest : Screen(now = LocalDateTime.of(2027, 1, 3, 0, 30), prepare = { unmark(1, SATURDAY - 1) }) {
    @Test fun yesterdayHasItsName() { assertFalse(sees("어제는 기록이 없어요")); find("금요일 약(1월 1일)은 기록이 없어요") }
    @Test fun theTimeIsAskedAfterMidnight() {
        tap("먹었어요"); tap("토요일 약"); waitFor("언제 먹었나요"); tap("아까 먹었는데 시간은 몰라요")
        rule.waitUntil(5_000) { garden.entry(1, SATURDAY) != null }; assertEquals(0L, garden.entry(1, SATURDAY)!!.at)
        tap("일요일 약(1월 3일)을 벌써"); rule.waitUntil(5_000) { garden.entry(1, SATURDAY + 1) != null }; assertEquals(clock.millis(), garden.entry(1, SATURDAY + 1)!!.at)
    }
}

class EarlyDoseTest : Screen(now = LocalDateTime.of(2027, 1, 3, 9, 0), prepare = { dose(1, SATURDAY + 1, Dose.TAKEN, halfPastMidnight) }) {
    @Test fun itsTimeCanBePutRight() {
        tap("혈압약"); tap("시간 고치기"); tap("확인"); wait()
        assertFalse(sees("아직 오지 않은 시간")); assertEquals(halfPastMidnight, garden.entry(1, SATURDAY + 1)!!.at)
    }
    companion object { val halfPastMidnight get() = LocalDateTime.of(2027, 1, 3, 0, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
}

class EveningPillTest : Screen(prepare = { save(habit(1)!!.copy(reminder = 22 * 60)) }) {
    @Test fun aTimeStillToComeIsNotTaken() { tap("혈압약"); tap("시간을 골라요"); tap("확인"); wait(); assertTrue(sees("아직 오지 않은 시간")); assertNull(garden.entry(1, SATURDAY)) }
}

class PastDaysTest : Screen() {
    @Test fun aPieceFromBeforeTheFirstWeekOpens() {
        rule.runOnUiThread { model.tab = Tab.HISTORY }; rule.waitForIdle()
        rule.onNode(hasContentDescription("꽃 조각보", substring = true)).performTouchInput { click(Offset(width * 0.5f / 13, height * 0.5f / 7)) }; rule.waitForIdle()
        assertTrue((model.look as Look.Day).day < garden.start!!)
    }
    @Test fun aFlowerThatOpensLaterIsTold() {
        rule.runOnUiThread { model.open(Page.Detail(4)) }; rule.waitForIdle()
        tap("12월 27일"); tap("했다면 눌러 주세요"); rule.waitUntil(5_000) { model.garden.value!!.bloomByDay[SATURDAY - 6]?.open == true }; wait()
        assertTrue(sees("만났어요"))
    }
}

/** The clock of the app, which lives longer than a flight. */
class ClockTest {
    @Test fun `it follows the phone to another time zone`() {
        clock.millis(); val home = TimeZone.getDefault()
        try { TimeZone.setDefault(TimeZone.getTimeZone("America/New_York")); assertEquals(ZoneId.systemDefault(), clock.zone) } finally { TimeZone.setDefault(home) }
    }
}
