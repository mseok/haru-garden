package dev.mseok.harugarden

import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.ui.DoseQuestion
import dev.mseok.harugarden.ui.headline
import dev.mseok.harugarden.ui.questionBefore
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DoseQuestionTest {
    private val morning = Habit(1, Kind.MEDICATION, "혈압약", "💊", reminder = 8 * 60 + 30, created = 0)
    private fun ask(hour: Int, minute: Int, habit: Habit = morning) = questionBefore(habit, 100, 4, LocalDateTime.of(2027, 1, 2, hour, minute))

    @Test fun `nothing is asked around the usual time`() { assertNull(ask(7, 0)); assertNull(ask(8, 30)); assertNull(ask(9, 29)); assertNull(ask(4, 0)); assertNull(ask(22, 0, morning.copy(reminder = null))) }
    @Test fun `an hour late the time is asked`() { assertEquals(DoseQuestion.When(morning, 100), ask(9, 30)); assertEquals(DoseQuestion.When(morning, 100), ask(23, 59)) }
    @Test fun `after midnight the day is asked first`() { assertEquals(DoseQuestion.WhichDay(morning, 100), ask(0, 0)); assertEquals(DoseQuestion.WhichDay(morning, 100), ask(3, 59)) }
    @Test fun `an evening pill at half past eleven is not late before midnight`() = assertNull(ask(23, 45, morning.copy(reminder = 23 * 60 + 30)))

    @Test fun `the headline counts down to the flower`() {
        assertEquals("세 가지를 하면 꽃이 펴요", headline(3, 0, null, paused = false, stopped = false))
        assertEquals("두 가지를 더 하면 꽃이 펴요", headline(3, 1, null, paused = false, stopped = false))
        assertEquals("하나만 더 하면 꽃이 펴요", headline(3, 2, null, paused = false, stopped = false))
        assertEquals("하나만 하면 꽃이 펴요", headline(1, 0, null, paused = false, stopped = false))
        assertEquals("코스모스를 만났어요", headline(3, 3, "코스모스", paused = false, stopped = false))
        assertEquals("오늘은 쉬는 날이에요", headline(0, 0, null, paused = false, stopped = false))
        assertEquals("쉬어가는 중이에요", headline(0, 0, null, paused = true, stopped = false))
        assertEquals("할 수 있는 것부터 해요", headline(2, 0, null, paused = false, stopped = true))
    }
}
