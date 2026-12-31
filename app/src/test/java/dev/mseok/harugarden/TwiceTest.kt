package dev.mseok.harugarden

import androidx.compose.ui.test.*
import dev.mseok.harugarden.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Two taps where one was meant, the second while the page or the sheet is still leaving. */
class TwiceTest : Screen() {
    private fun twice(label: String, wait: Int) {
        val place = find(label).fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        val root = find(label).fetchSemanticsNode().root!!
        fun click() = rule.onAllNodes(isRoot()).filterToOne(SemanticsMatcher("the same window") { it.root === root }).performTouchInput { click(place) }
        click(); repeat(wait / 16) { rule.mainClock.advanceTimeBy(16); Thread.sleep(16) }; runCatching { click() } // The window may be gone.
        rule.mainClock.autoAdvance = true; Thread.sleep(300); rule.waitForIdle()
    }
    @Test fun oneHabitIsAdded() {
        rule.runOnUiThread { model.open(Page.Habits); model.open(Page.Edit(null)) }; rule.waitForIdle(); val before = garden.habits.size
        twice("책 읽기", 160); assertEquals(before + 1, garden.habits.size); assertEquals(listOf(Page.Habits), model.pages.toList())
    }
    /** The page is closed again before it has fully come in. */
    @Test fun oneHabitIsAddedInAHurry() {
        val before = garden.habits.size; rule.mainClock.autoAdvance = false
        rule.runOnUiThread { model.open(Page.Habits); model.open(Page.Edit(null)) }; repeat(4) { rule.mainClock.advanceTimeByFrame() }
        twice("책 읽기", 160); assertEquals(before + 1, garden.habits.size); assertEquals(listOf(Page.Habits), model.pages.toList())
    }
    @Test fun undoKnowsWhatWasThereBefore() {
        val today = model.today.value
        runBlocking { store.dose(1, today, Dose.TAKEN, clock.millis() - 1_800_000) }; rule.waitUntil(5_000) { model.garden.value!!.entry(1, today) != null }
        val before = garden.entry(1, today)
        tap("혈압약"); tap("잘못 적었어요"); twice("안 먹었어요", 112); assertEquals(Dose.NOT_TAKEN, garden.entry(1, today)!!.dose)
        tap("되돌리기"); rule.waitUntil(5_000) { garden.entry(1, today) == before }
    }
}

class BeginTwiceTest : Screen(demo = false) {
    @Test fun oneGardenIsPlanted() {
        tap("씨앗 심기"); val start = find("시작하기"); start.performClick(); runCatching { start.performClick() }
        rule.waitUntil(5_000) { model.garden.value?.start != null }; Thread.sleep(300); rule.waitForIdle()
        assertEquals(garden.habits.map { it.name }.distinct(), garden.habits.map { it.name })
    }
}
