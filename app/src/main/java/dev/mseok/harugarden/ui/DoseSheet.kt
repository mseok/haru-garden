package dev.mseok.harugarden.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.sinceDayStart
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Something about a dose that only the user can answer. */
sealed interface DoseQuestion {
    val habit: Habit
    /** Between midnight and the start of the new day it is unclear which day's dose is meant. */
    data class WhichDay(override val habit: Habit, val today: Long) : DoseQuestion
    /** Long after the reminder, "taken" need not mean "taken just now". */
    data class When(override val habit: Habit, val day: Long) : DoseQuestion
    data class Correct(override val habit: Habit, val day: Long) : DoseQuestion
}

/** The same for every medicine, because the right thing to do after a missed dose differs between medicines. */
const val MISSED_DOSE = "빠뜨린 약을 채우려고 한꺼번에 2회분을 먹지 마세요. 지금 어떻게 할지는 약 설명서를 보거나 약사, 의사에게 물어보세요."

private const val LATE_MINUTES = 60

/** What has to be asked before "먹었어요" can be written down with the right day and time, or null when it is clear. */
fun questionBefore(habit: Habit, today: Long, dayStartsAt: Int, now: LocalDateTime): DoseQuestion? =
    if (now.hour < dayStartsAt) DoseQuestion.WhichDay(habit, today) else whenBefore(habit, today, dayStartsAt, now)

/** The second half of it, once the day is clear. */
fun whenBefore(habit: Habit, today: Long, dayStartsAt: Int, now: LocalDateTime): DoseQuestion.When? = DoseQuestion.When(habit, today).takeIf {
    habit.reminder != null && sinceDayStart(now.hour * 60 + now.minute, dayStartsAt) - sinceDayStart(habit.reminder, dayStartsAt) >= LATE_MINUTES
}

@Composable
fun DoseSheet(model: AppModel, garden: Garden, question: DoseQuestion, today: Long, onDismiss: () -> Unit) {
    val habit = question.habit
    var picking by remember { mutableStateOf(false) }
    val day = when (question) { is DoseQuestion.WhichDay -> question.today; is DoseQuestion.When -> question.day; is DoseQuestion.Correct -> question.day }
    val entry = garden.entry(habit.id, day)
    // Left open overnight, "just now" would be written down for the day before.
    LaunchedEffect(today) { if (question !is DoseQuestion.Correct && day != today) onDismiss() }
    Sheet(onDismiss) { close ->
        when (question) {
            is DoseQuestion.WhichDay -> {
                SheetTitle("어느 날 ${habit.name}인가요?", support = "자정이 지나서 한 번 확인할게요.")
                Group {
                    listOf(day to "아직 기록이 없어요", day + 1 to "아침 것을 미리 먹었을 때").forEachIndexed { i, (which, line) ->
                        val taken = garden.entry(habit.id, which)?.takeIf { it.dose == Dose.TAKEN }
                        ListRow(
                            "${weekday(which)}요일 약", index = i, count = 2, medicine = true,
                            support = "${shortDate(which)} · " + if (taken == null) line else if (taken.at > 0) "${clock(taken.at)}에 이미 먹었어요" else "이미 먹었어요",
                            onClick = if (taken != null) null else { {
                                val late = if (which == day) whenBefore(habit, day, garden.dayStartsAt, LocalDateTime.now(clock)) else null
                                if (late != null) model.question = late else { model.dose(habit, which, Dose.TAKEN); close() }
                            } },
                            trailing = if (taken != null) { { MedTick(Modifier.padding(end = 10.dp)) } } else null,
                        )
                    }
                }
            }
            is DoseQuestion.When -> {
                SheetTitle("${josa(habit.name, "을", "를")} 언제 먹었나요?")
                Group {
                    val now = remember { clock.millis() }
                    Answer("방금 먹었어요", 0, 3, clock(now), taken = true) { model.dose(habit, day, Dose.TAKEN); close() }
                    Answer("아까 먹었어요", 1, 3, "시간을 골라요", taken = true) { picking = true }
                    Answer("아까 먹었는데 시간은 몰라요", 2, 3, taken = true) { model.dose(habit, day, Dose.TAKEN, 0); close() }
                }
            }
            is DoseQuestion.Correct -> Correction(model, habit, day, today, entry, { picking = true }, close)
        }
    }
    if (picking) TimeDialog(
        if (entry != null && entry.at > 0) time(entry.at) else habit.reminder?.let { LocalTime.of(it / 60, it % 60) } ?: LocalTime.of(8, 0), "먹은 시간",
        onPick = { picked ->
            // A time before the day starts belongs to the following calendar date.
            // Unless the pill was taken ahead, in the night before its day began.
            val ahead = entry != null && entry.at > 0 && entry.at < date(day).atTime(garden.dayStartsAt, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val at = date(day).plusDays(if (picked.hour < garden.dayStartsAt && !ahead) 1 else 0).atTime(picked).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            if (at > clock.millis() + 60_000) model.say("아직 오지 않은 시간이에요. 오전과 오후를 확인해 주세요.")
            else { model.dose(habit, day, Dose.TAKEN, at, replace = true); picking = false; onDismiss() }
        },
        onDismiss = { picking = false },
    )
}

/** "Taken" opens on the answer. Taking it away needs a second, separate tap, because that would invite a second pill. */
@Composable
private fun Correction(model: AppModel, habit: Habit, day: Long, today: Long, entry: Entry?, onTime: () -> Unit, close: () -> Unit) {
    var wrong by remember { mutableStateOf(false) }
    val name = if (day == today) habit.name else "${shortDate(day)} ${habit.name}"
    fun record(dose: Dose) { model.dose(habit, day, dose, 0, replace = true); close() }
    if (entry?.dose == Dose.TAKEN && !wrong) {
        SheetTitle(name)
        Group {
            ListRow(
                if (entry.at > 0) "${clock(entry.at)}에 먹었어요" else "먹었어요", index = 0, count = 2, support = if (entry.at > 0) null else "시간은 적지 않았어요",
                medicine = true, trailing = { MedTick(Modifier.padding(end = 10.dp)) },
            )
            Answer(if (entry.at > 0) "시간 고치기" else "시간 적기", 1, 2, onClick = onTime)
        }
        TextButton({ wrong = true }, Modifier.padding(top = 8.dp)) { Text("잘못 적었어요") }
        return
    }
    SheetTitle(name, support = when (entry?.dose) {
        Dose.TAKEN -> "먹었다고 적은 것을 무엇으로 바꿀까요?"
        Dose.NOT_TAKEN -> "안 먹은 것으로 적혀 있어요."
        Dose.UNSURE -> "잘 모르겠다고 적혀 있어요."
        null -> "아직 기록이 없어요."
    })
    val taken = entry?.dose == Dose.TAKEN
    val count = (if (taken) 0 else 2) + 2 + if (entry != null) 1 else 0
    var next = 0
    Group {
        if (!taken) {
            Answer("먹었어요", next++, count, "시간을 골라요", taken = true, onClick = onTime)
            Answer("먹었는데 시간은 몰라요", next++, count, taken = true) { record(Dose.TAKEN) }
        }
        Answer("안 먹었어요", next++, count) { record(Dose.NOT_TAKEN) }
        Answer("잘 모르겠어요", next++, count) { record(Dose.UNSURE) }
        if (entry != null) Answer("기록 지우기", next, count) { model.uncheck(habit, day); close() }
    }
    if (day < today || !taken) {
        Hint(MISSED_DOSE, Modifier.padding(top = 14.dp))
        if (habit.note.isNotBlank()) Hint("내가 적어둔 안내: ${habit.note}", Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun Answer(text: String, index: Int, count: Int, support: String? = null, taken: Boolean = false, onClick: () -> Unit) =
    ListRow(text, index = index, count = count, support = support, medicine = taken, minHeight = 60.dp, onClick = onClick)
