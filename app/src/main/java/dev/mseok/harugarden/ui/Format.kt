package dev.mseok.harugarden.ui

import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.workout.minutes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

val WEEKDAYS = listOf("월", "화", "수", "목", "금", "토", "일")

fun date(day: Long): LocalDate = LocalDate.ofEpochDay(day)
fun weekday(day: Long): String = WEEKDAYS[date(day).dayOfWeek.value - 1]
fun shortDate(day: Long): String = date(day).let { "${it.monthValue}월 ${it.dayOfMonth}일" }
fun longDate(day: Long): String = "${shortDate(day)} ${weekday(day)}요일"

fun time(at: Long): LocalTime = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime()
fun clock(at: Long): String = time(at).let { "%02d:%02d".format(it.hour, it.minute) }
fun minuteOfDay(minutes: Int): String = "%s %d:%02d".format(if (minutes < 720) "오전" else "오후", (minutes / 60 + 11) % 12 + 1, minutes % 60)

/** 받침이 있으면 [with], 없으면 [without]: "약"+"을", "운동"+"을", "Anki"+"를". */
fun josa(word: String, with: String, without: String): String {
    val last = word.replace(BRACKETS, "").lastOrNull { it.isLetterOrDigit() } ?: return word + without
    return word + if (if (last in '가'..'힣') (last - '가') % 28 != 0 else last.lowercaseChar() in "013678lmn") with else without
}
private val BRACKETS = Regex("\\(.*?\\)") // "혈압약(아침)을"

/** Keeps the shape of a day's plant the same wherever it is drawn. */
fun plantSeed(day: Long): Int = (day * 2_654_435_761L and 0x7FFFFFFF).toInt()

private val COUNTS = listOf("", "한", "두", "세", "네", "다섯", "여섯", "일곱")
/** "한 가지", "두 가지" ... and digits once they are easier to read. */
fun things(count: Int): String = if (count in 1..7) "${COUNTS[count]} 가지" else "${count}가지"

/** "오늘" is left out, any other day is named. */
private fun on(day: Long, today: Long) = if (day == today) "" else "${shortDate(day)} "

/** What was just written about a medicine, said back so that nobody has to look twice. */
fun doseReceipt(name: String, day: Long, today: Long, dose: Dose, at: Long): String = "${on(day, today)}$name, " + when {
    dose == Dose.NOT_TAKEN -> "안 먹은 것으로 적었어요"
    dose == Dose.UNSURE -> "잘 모르겠다고 적었어요"
    at > 0 -> "${clock(at)}에 먹었다고 적었어요"
    else -> "먹었다고 적었어요"
}
fun removed(name: String, day: Long, today: Long): String = "${on(day, today)}$name 기록을 지웠어요"
fun checked(name: String, day: Long, today: Long): String = "${on(day, today)}${josa(name, "을", "를")} 체크했어요"
