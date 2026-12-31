package dev.mseok.harugarden

import dev.mseok.harugarden.data.*
import dev.mseok.harugarden.ui.josa
import dev.mseok.harugarden.ui.minuteOfDay
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private val monday = LocalDate.of(2027, 1, 4).toEpochDay()
    private val read = Habit(1, Kind.HABIT, "책", "📖", created = monday)
    private val pill = Habit(2, Kind.MEDICATION, "약", "💊", created = monday)
    private val gym = Habit(3, Kind.WORKOUT, "운동", "💪", days = 0b0010101, created = monday)
    private fun done(vararg offsets: Int, habit: Long = 1) = offsets.map { Entry(habit, monday + it, 1) }
    private fun run(entries: List<Entry>, today: Int, habits: List<Habit> = listOf(read, pill), strength: Set<Long> = emptySet(), pauses: List<LongRange> = emptyList()) =
        journey(habits, entries, strength, pauses, monday, monday + today)

    @Test fun `the small hours belong to the day before`() {
        val day = LocalDate.of(2027, 1, 5).toEpochDay()
        assertEquals(day - 1, logicalDay(LocalDateTime.of(2027, 1, 5, 3, 59), 4))
        assertEquals(day, logicalDay(LocalDateTime.of(2027, 1, 5, 4, 0), 4))
        assertEquals(day, logicalDay(LocalDateTime.of(2027, 1, 5, 0, 0), 0))
    }

    @Test fun `two misses a week are covered and the third ends the chain`() {
        val j = run(done(0, 1, 4), 5) // Wed and Thu missed
        assertEquals(Mark.SHIELDED, j.marks[monday + 2]); assertEquals(Mark.SHIELDED, j.marks[monday + 3])
        assertEquals(3, j.chain); assertEquals(0, j.shieldsLeft)
        val broken = run(done(0, 1), 5) // Wed, Thu, Fri missed
        assertEquals(Mark.EMPTY, broken.marks[monday + 4]); assertEquals(0, broken.chain); assertEquals(2, broken.best); assertEquals(2, broken.totalActive)
    }

    @Test fun `shields come back on Monday`() {
        val j = run(done(0, 1, 2, 3, 4), 7)
        assertEquals(2, j.shieldsLeft); assertEquals(5, j.chain)
    }

    @Test fun `an unfinished today is never a miss`() {
        val j = run(done(0, 1), 2)
        assertEquals(Mark.OPEN, j.marks[monday + 2]); assertEquals(2, j.chain); assertEquals(2, j.shieldsLeft)
        assertEquals(2, j.recentPlanned); assertEquals(2, j.recentActive)
    }

    @Test fun `medicine never touches the garden`() {
        val onlyPills = run(done(0, 1, 2, habit = 2), 3)
        assertEquals(0, onlyPills.totalActive); assertEquals(0, onlyPills.chain)
        assertFalse(shouldOpen(monday, listOf(read, pill), done(0, habit = 2), emptySet()))
        assertTrue("open without the pill", shouldOpen(monday, listOf(read, pill), done(0), emptySet()))
        assertTrue(dueOn(monday, listOf(pill), emptySet()).isEmpty())
    }

    @Test fun `days off and pauses are on plan`() {
        val j = run(done(0, 2, habit = 3), 3, listOf(gym))
        assertEquals(Mark.REST, j.marks[monday + 1]); assertEquals(2, j.chain); assertEquals(2, j.shieldsLeft)
        val away = run(done(0), 5, pauses = listOf(monday + 1..monday + 4))
        assertEquals(Mark.PAUSED, away.marks[monday + 3]); assertEquals(1, away.chain); assertTrue(away.comebacks.isEmpty())
    }

    @Test fun `no strength work is due the day after strength work`() {
        assertEquals(listOf(gym), dueOn(monday + 2, listOf(gym), emptySet()))
        assertTrue(dueOn(monday + 2, listOf(gym), setOf(monday + 1)).isEmpty())
        assertEquals("doing it today keeps it due today", listOf(gym), dueOn(monday, listOf(gym), setOf(monday)))
    }

    @Test fun `coming back is celebrated once a week`() {
        assertEquals(setOf(monday + 2), run(done(0, 2, 4), 5).comebacks)
        assertEquals(setOf(monday + 9), run(done(0, 9), 9).comebacks)
        assertTrue("the first day ever is not a comeback", run(done(3), 3).comebacks.isEmpty())
    }

    @Test fun `unused shields become butterflies only after a week that was used`() {
        assertEquals(mapOf(monday to 2), run(done(0, 1, 2, 3, 4, 5, 6), 7).savedShields)
        assertEquals(mapOf(monday to 1), run(done(0, 1, 2, 4, 5, 6), 7).savedShields)
        assertTrue(run(done(0), 7).savedShields.isEmpty())
        assertTrue("not before the week is over", run(done(0, 1, 2, 3, 4, 5, 6), 6).savedShields.isEmpty())
    }

    @Test fun `a flower needs the whole plan or anything at all on a free day`() {
        val two = listOf(read, gym)
        assertFalse(shouldOpen(monday, two, done(0), emptySet()))
        assertTrue(shouldOpen(monday, two, done(0) + done(0, habit = 3), setOf(monday)))
        assertTrue("workout not due after yesterday's", shouldOpen(monday + 2, two, done(2), setOf(monday + 1)))
        assertFalse(shouldOpen(monday, two, emptyList(), emptySet()))
        val weekdaysOnly = read.copy(days = 0b0011111)
        assertTrue(shouldOpen(monday + 5, listOf(weekdaysOnly), done(5), emptySet()))
    }

    @Test fun `no plant repeats until all 144 are found and sets finish in order`() {
        val found = LinkedHashSet<Pair<Int, Int>>()
        repeat(144) { assertTrue(found.add(nextPlant(found, 42, monday))) }
        found.toList().chunked(12).forEachIndexed { i, chunk -> assertEquals(1, chunk.map { it.first / 12 to it.second }.toSet().size); assertEquals(i % 4, chunk[0].first / 12) }
        val later = (0L..99L).map { nextPlant(found, 42, monday + it) }
        assertTrue("every plant can come again, not one for ever", later.toSet().size > 40)
        assertNotEquals("another garden, another order", (0..5).map { nextPlant(emptySet(), it.toLong(), monday) }.toSet().size, 1)
    }

    @Test fun `seasons are four weeks from the first Monday`() {
        val thursday = monday + 3
        assertEquals(0, seasonOf(monday + 27, thursday)); assertEquals(1, seasonOf(monday + 28, thursday)); assertEquals(monday + 28, seasonStart(1, thursday))
    }

    @Test fun `pauses survive being written down`() {
        val pauses = listOf(5L..9L, 20L..22L)
        assertEquals(pauses, parsePauses(pauses.asText())); assertTrue(parsePauses(null).isEmpty()); assertTrue(parsePauses("").isEmpty())
    }

    @Test fun `korean text`() {
        assertEquals("약을", josa("약", "을", "를")); assertEquals("걷기를", josa("걷기", "을", "를"))
        assertEquals("오전 12:05", minuteOfDay(5)); assertEquals("오후 12:30", minuteOfDay(750)); assertEquals("오전 8:30", minuteOfDay(510)); assertEquals("오후 11:00", minuteOfDay(1380))
    }

    @Test fun `changing the weekdays does not rewrite the past`() {
        val changed = read.copy(days = EVERY_DAY, pastDays = "${monday + 7}:31,${monday + 9}:1,")
        assertEquals(31, changed.daysOn(monday)); assertEquals(1, changed.daysOn(monday + 8)); assertEquals(EVERY_DAY, changed.daysOn(monday + 9))
        assertEquals(Mark.REST, run(done(0, 1, 2, 3, 4), 10, listOf(changed)).marks[monday + 5])
    }

    @Test fun `anything done during a pause opens the flower`() {
        val two = listOf(read, read.copy(id = 9))
        assertFalse(shouldOpen(monday, two, done(0), emptySet())); assertTrue(shouldOpen(monday, two, done(0), emptySet(), listOf(monday..monday + 2)))
    }

    @Test fun `three empty days in a row may have been a rest`() {
        assertNull("two are what the umbrellas are for", unannouncedRest(run(done(0, 1), 4)))
        assertEquals(monday + 2..monday + 4, unannouncedRest(run(done(0, 1), 5)))
        assertNull("something was done since", unannouncedRest(run(done(0, 1, 5), 6)))
        assertNull("already written down", unannouncedRest(run(done(0, 1), 5, pauses = listOf(monday + 2..monday + 4))))
        assertEquals("days without a plan at the edges do not count", monday + 2..monday + 7, unannouncedRest(run(emptyList(), 9, listOf(gym.copy(created = monday + 1)))))
    }
}
