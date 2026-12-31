package dev.mseok.harugarden

import dev.mseok.harugarden.data.Bloom
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.EVERY_DAY
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Session
import dev.mseok.harugarden.ui.Cell
import dev.mseok.harugarden.ui.calendarPages
import dev.mseok.harugarden.ui.canEdit
import dev.mseok.harugarden.ui.cellOf
import dev.mseok.harugarden.ui.counts
import dev.mseok.harugarden.ui.date
import dev.mseok.harugarden.ui.dayLine
import dev.mseok.harugarden.ui.dayList
import dev.mseok.harugarden.ui.doneAt
import dev.mseok.harugarden.ui.facts
import dev.mseok.harugarden.ui.patchwork
import dev.mseok.harugarden.ui.tracks
import dev.mseok.harugarden.workout.LadderId
import dev.mseok.harugarden.workout.Move
import dev.mseok.harugarden.workout.SessionType
import dev.mseok.harugarden.workout.SetLog
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRulesTest {
    private val start = LocalDate.of(2022, 1, 24).toEpochDay()
    private val today = start + 1800
    private val pill = Habit(1, Kind.MEDICATION, "혈압약", "💊", created = start)
    private val anki = Habit(2, Kind.ANKI, "Anki", "🧠", created = start)
    private val gym = Habit(3, Kind.WORKOUT, "운동", "💪", days = 0b0010101, created = start)
    private val walk = Habit(4, Kind.HABIT, "걷기", "🚶", created = start + 20)
    private fun at(day: Long, hour: Int, minute: Int) = date(day).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun garden(entries: List<Entry> = emptyList(), habits: List<Habit> = listOf(pill, anki, gym, walk), blooms: List<Bloom> = emptyList(), sessions: List<Session> = emptyList(), vararg prefs: Pair<String, String>) =
        Garden(habits, entries, blooms, emptyList(), sessions, mapOf(Prefs.START to "$start") + prefs)

    @Test fun `what may still be changed`() {
        val g = garden(listOf(Entry(1, today + 1, 1, Dose.TAKEN, 5)))
        assertTrue(canEdit(g, walk, today - 7, today)); assertFalse(canEdit(g, walk, today - 8, today)); assertFalse(canEdit(g, walk, today + 1, today))
        assertFalse("a workout is recorded by doing it", canEdit(g, gym, today, today))
        assertFalse(canEdit(g, walk.copy(archived = today), today - 1, today))
        assertTrue("a pill taken ahead of its day", canEdit(g, pill, today + 1, today)); assertFalse(canEdit(garden(), pill, today + 1, today))
        val young = garden(prefs = arrayOf(Prefs.START to "$today"))
        assertTrue(canEdit(young, pill, today - 1, today)); assertFalse("no flowers from before the garden", canEdit(young, walk, today - 1, today))
    }

    @Test fun `every day of a calendar tells what it was`() {
        val trained = today - 4 // A Wednesday, so the plan of Friday stays.
        val g = garden(sessions = listOf(Session(1, trained, 0, 20, SessionType.FULL, emptyList())))
        fun cell(habit: Habit, day: Long, entry: Entry? = null, pauses: List<LongRange> = emptyList()) = cellOf(g, habit, entry, day, today, pauses)
        assertEquals(Cell.FREE, cell(walk, today - 7)); assertEquals("a missed day is simply empty", Cell.BLANK, cell(walk, today - 8))
        assertEquals(Cell.OUTSIDE, cell(walk, start + 19)); assertEquals(Cell.OUTSIDE, cell(walk, today + 1)); assertEquals(Cell.OUTSIDE, cell(walk.copy(archived = today - 30), today - 29))
        assertEquals("the day after a workout", Cell.REST, cell(gym.copy(days = EVERY_DAY), trained + 1)); assertEquals(Cell.BLANK, cell(gym.copy(days = EVERY_DAY), trained + 2))
        assertEquals(Cell.REST, cell(walk, today - 20, pauses = listOf(today - 21..today - 19))); assertEquals("medicine knows no pause", Cell.BLANK, cell(pill, today - 20, pauses = listOf(today - 21..today - 19)))
        assertEquals(Cell.UNSURE, cell(pill, today - 9, Entry(1, today - 9, 0, Dose.UNSURE))); assertEquals(Cell.NOT_TAKEN, cell(pill, today - 9, Entry(1, today - 9, 0, Dose.NOT_TAKEN)))
    }

    @Test fun `the last page is always the last four weeks`() {
        val second = LocalDate.of(2027, 1, 2).toEpochDay()
        fun titles(first: LocalDate, today: Long) = calendarPages(first.toEpochDay(), today).map { "${date(it.first)}..${date(it.last)}" }
        assertEquals(listOf("2026-11-01..2026-11-30", "2026-12-01..2026-12-31", "2026-12-06..2027-01-02"), titles(LocalDate.of(2026, 11, 20), second))
        assertEquals(listOf("2027-01-01..2027-01-31", "2027-01-02..2027-01-29"), titles(LocalDate.of(2027, 1, 1), second + 27))
        assertEquals("a habit that began today", listOf("2026-12-26..2027-01-02"), titles(LocalDate.of(2027, 1, 2), second))
    }

    @Test fun `the usual time is the one of doing, not of writing down`() {
        // Around midnight, and once written down two days later.
        val late = listOf(23 to 40, 0 to 10, 23 to 50, 0 to 20, 23 to 58).mapIndexed { i, (h, m) -> Entry(2, today - i, 1, at = at(today - i + if (h < 4) 1 else 0, h, m)) }
        assertEquals("just before midnight, rounded", 0, facts(late + Entry(2, today - 9, 1, at = at(today - 7, 9, 0)), today, 4).usual)
        assertNull("too few to say", facts(late.take(4), today, 4).usual)
        assertNull(doneAt(Entry(2, today - 9, 1, at = at(today - 7, 9, 0)), 4))
        assertEquals("a dose keeps its time", "23:55", doneAt(Entry(1, today, 1, Dose.TAKEN, at(today - 1, 23, 55)), 4))
    }

    @Test fun `no day is called a failure`() {
        val g = garden(listOf(Entry(2, today - 9, 1), Entry(4, today - 9, 1)), habits = listOf(anki, walk))
        val lines = (start - 1..today + 1).map { dayLine(g, g.journey(today), it, today) }
        assertTrue(lines.none { (a, b) -> listOf("실패", "못", "놓", "끊").any { it in a + b } })
        assertEquals("정원을 심기 전이에요", lines.first().first); assertEquals("아직 오지 않은 날이에요", lines.last().first)
        assertEquals("정원을 돌본 날" to "두 가지를 했어요.", dayLine(g, g.journey(today), today - 9, today))
        assertEquals("기록이 없는 날이에요" to null, dayLine(g, g.journey(today), today - 400, today))
    }

    @Test fun `five years open as fast as one week`() {
        val days = (start..today).toList()
        val entries = days.flatMap { d -> listOfNotNull(Entry(1, d, 1, Dose.TAKEN, at(d, 8, 30)), Entry(2, d, 1, at = at(d, 21, 0)).takeIf { d % 5 != 0L }, Entry(4, d, 1, at = at(d, 18, 0)).takeIf { d % 3 != 0L }, Entry(3, d, 2, at = at(d, 19, 0)).takeIf { d % 7 == 4L }) }
        val sessions = days.filter { it % 7 == 4L }.map { Session(it, it, 0, 25, SessionType.FULL, listOf(SetLog(LadderId.PUSH, Move.PUSHUP, 8, listOf(8, 8, 7)), SetLog(LadderId.SQUAT, Move.SQUAT, 8, listOf(9, 9, 9)))) }
        val blooms = days.filter { it % 2 == 0L }.map { Bloom(it, (it % 48).toInt(), (it % 3).toInt(), true) }
        fun open(): Long {
            val g = garden(entries, blooms = blooms, sessions = sessions) // Nothing is remembered from the time before.
            val journey = g.journey(today)
            val begin = System.nanoTime()
            val tab = patchwork(g, journey, today).also { assertEquals(26, it.weeks) } to counts(g, today)
            val own = g.entries.filter { it.habitId == 1L }.associateBy { it.day }
            facts(own.values, today, 4); calendarPages(start, today); g.pauses.let { p -> (today - 34..today).forEach { cellOf(g, pill, own[it], it, today, p) } }
            tracks(g.sessions); dayList(g, today - 3, today); dayLine(g, journey, today - 3, today)
            assertEquals(1801, tab.second[1]!!.all)
            return System.nanoTime() - begin
        }
        repeat(20) { open() }
        val millis = List(9) { open() / 1e6 }.sorted()[4]
        println("history of ${entries.size} records in $millis ms")
        assertTrue("$millis ms", millis < 25)
    }
}
