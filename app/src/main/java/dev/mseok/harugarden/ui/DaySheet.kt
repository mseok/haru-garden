package dev.mseok.harugarden.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Look
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Journey
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.data.Session
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.journey
import dev.mseok.harugarden.data.logicalDay
import dev.mseok.harugarden.data.seasonOf
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.flora.drawPlant
import dev.mseok.harugarden.workout.SessionType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Whether a record may still be written or changed by hand: for a week, and never for a workout, which is recorded by
 * doing it. Medicine can be put right from before the garden began, and when it was taken ahead of its day.
 */
fun canEdit(garden: Garden, habit: Habit, day: Long, today: Long): Boolean = habit.archived == null && when (habit.kind) {
    Kind.WORKOUT -> false
    Kind.MEDICATION -> day in today - EDITABLE_DAYS..today || day > today && garden.entry(habit.id, day) != null
    else -> day in maxOf(today - EDITABLE_DAYS, garden.start ?: today)..today
}

/** The rows of one day. [free] was not planned, but done anyway or still open to be filled in. */
data class DayList(val medicine: List<Habit>, val due: List<Habit>, val free: List<Habit>)

fun dayList(garden: Garden, day: Long, today: Long): DayList {
    val (medicine, habits) = garden.habits.filter { it.activeOn(day) || garden.entry(it.id, day) != null }.partition { it.kind == Kind.MEDICATION }
    val planned = if (garden.pauses.any { day in it }) emptySet() else garden.due(day).map { it.id }.toSet()
    val (due, rest) = habits.partition { it.id in planned }
    return DayList(medicine, due, rest.filter { garden.entry(it.id, day) != null || canEdit(garden, it, day, today) })
}

/** What a day was, and one more line about it. Neither ever says that something was missed. */
fun dayLine(garden: Garden, journey: Journey, day: Long, today: Long): Pair<String, String?> {
    val bloom = garden.bloomByDay[day]?.takeIf { it.open }
    val back = "다시 온 날이에요. 금빛 나비가 찾아왔어요.".takeIf { day in journey.comebacks }
    val planned = if (garden.pauses.any { day in it }) emptyList() else garden.due(day)
    val left = planned.count { garden.entry(it.id, day) == null }
    val fill = "했다면 눌러서 채워 주세요.".takeIf { day >= today - EDITABLE_DAYS }
    return when {
        bloom != null -> Flora.species[bloom.species].let { "${josa(it.name, "을", "를")} 만난 날" to (back ?: it.line) }
        day > today -> "아직 오지 않은 날이에요" to if (planned.isEmpty()) "쉬는 날이에요." else "${things(planned.size)}가 계획되어 있어요."
        day < journey.start -> "정원을 심기 전이에요" to null
        else -> when (journey.marks[day]) {
            Mark.ACTIVE -> if (day == today) "꽃이 자라고 있어요" to (back ?: "${things(left)}를 더 하면 펴요.") else "정원을 돌본 날" to (back ?: "${things(garden.activeOn(day))}를 했어요.")
            Mark.PAUSED -> "쉬어간 날" to "계획을 쉬기로 한 날이에요."
            Mark.OPEN -> if (planned.isEmpty()) "오늘은 쉬는 날이에요" to "하고 싶은 걸 하나만 해도 꽃이 펴요." else "꽃은 아직 피기 전이에요" to "${things(left)}를 하면 펴요."
            Mark.REST -> "쉬는 날이었어요" to "계획이 없던 날이에요."
            Mark.SHIELDED -> "우산이 지켜준 날" to fill
            else -> "기록이 없는 날이에요" to fill
        }
    }
}

/** When something was done, or null when that was written down on another day. The time of a dose is always kept as it was said. */
fun doneAt(entry: Entry, dayStartsAt: Int): String? = entry.at.takeIf {
    it > 0 && (entry.dose != null || logicalDay(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()), dayStartsAt) == entry.day)
}?.let(::clock)

fun doseLine(entry: Entry?): String = when (entry?.dose) {
    null -> "기록이 없어요"
    Dose.TAKEN -> if (entry.at > 0) "${clock(entry.at)}에 먹었어요" else "먹었어요. 시간은 적지 않았어요"
    Dose.NOT_TAKEN -> "안 먹은 것으로 적었어요"
    Dose.UNSURE -> "먹었는지 잘 모르겠다고 적었어요"
}

private fun doneLine(garden: Garden, habit: Habit, entry: Entry?, sessions: List<Session>, day: Long, today: Long): String = when {
    sessions.isNotEmpty() -> "${sessions.sumOf { it.minutes }}분" + sessions.flatMap { it.sets }.distinctBy { it.move }.size.let { if (it > 1) " · ${it}가지 동작" else "" } +
        (sessions.map { it.type }.distinct().singleOrNull()?.takeIf { it != SessionType.FULL }?.let { " · ${it.label}" } ?: "")
    entry != null -> (doneAt(entry, garden.dayStartsAt)?.let { "${it}에 " } ?: "") + if (habit.kind == Kind.ANKI && entry.level >= 2) "카드를 다 봤어요" else "했어요"
    day > today -> habit.anchor.ifBlank { habit.reminder?.let { "${minuteOfDay(it)} 알림" } ?: if (habit.kind == Kind.WORKOUT) "운동하는 날" else "하루 중 아무 때나" }
    habit.kind == Kind.WORKOUT && day == today -> "눌러서 운동을 열어요. 끝내면 저절로 적혀요"
    habit.kind == Kind.WORKOUT && day >= today - EDITABLE_DAYS -> "기록이 없어요. 운동은 끝내면 저절로 적혀요"
    canEdit(garden, habit, day, today) && day < today -> "기록이 없어요. 했다면 눌러 주세요"
    day == today -> "아직 기록이 없어요"
    else -> "기록이 없어요"
}

/** One medicine on one day. Tapping it opens the question that puts it right. */
@Composable
fun DoseRow(model: AppModel, garden: Garden, habit: Habit, day: Long, today: Long, index: Int = 0, count: Int = 1) {
    val med = medColors
    val entry = garden.entry(habit.id, day)
    val open = canEdit(garden, habit, day, today)
    ListRow(
        habit.name, if (open) Modifier else Modifier.semantics(mergeDescendants = true) {}, index, count, if (day > today && entry == null) habit.reminder?.let { "${minuteOfDay(it)} 알림" } ?: "아직 오지 않은 날이에요" else doseLine(entry), habit.icon, medicine = true,
        onClick = if (open) { { model.question = DoseQuestion.Correct(habit, day) } } else null, clickLabel = "기록 고치기",
        trailing = {
            if (entry?.dose == Dose.TAKEN) MedTick(Modifier.padding(end = 10.dp))
            if (open) Text(if (entry == null) "적기" else "고치기", Modifier.padding(end = 10.dp), med.med, style = MaterialTheme.typography.labelLarge)
        },
    )
}

/** One habit on one day. Within the week the whole row is the check; a workout shows its movements instead. */
@Composable
fun DoneRow(model: AppModel, garden: Garden, habit: Habit, day: Long, today: Long, index: Int = 0, count: Int = 1) {
    val entry = garden.entry(habit.id, day)
    val open = canEdit(garden, habit, day, today)
    val haptics = LocalHapticFeedback.current
    var done by remember(entry != null) { mutableStateOf(entry != null) } // Answers the finger at once; the record follows.
    val sessions = remember(garden, day) { if (habit.kind == Kind.WORKOUT) garden.sessions.filter { it.day == day } else emptyList() }
    val start = habit.kind == Kind.WORKOUT && day == today // Also after a light one: the strength workout may still come.
    ListRow(
        habit.name, if (open || start) Modifier else Modifier.semantics(mergeDescendants = true) {}, index, count, doneLine(garden, habit, entry, sessions, day, today), habit.icon,
        iconTint = if (done || day >= today) gardenColors.leaf else gardenColors.inkSoft,
        onClick = if (start) { { model.open(Page.Workout) } } else null, clickLabel = "운동 열기",
        gesture = if (!open) null else Modifier.toggleable(done, role = Role.Checkbox) {
            done = it
            haptics.performHapticFeedback(if (it) HapticFeedbackType.Confirm else HapticFeedbackType.TextHandleMove)
            if (it) model.check(habit, day) else model.uncheck(habit, day)
        },
        trailing = when {
            open || entry != null -> { { Box(Modifier.size(56.dp), Alignment.Center) { BlossomMark(done, extra = done && (entry?.level ?: 0) >= 2) }; if (start) Next() } }
            start -> { { Next() } }
            else -> null
        },
        below = if (sessions.all { it.sets.isEmpty() }) null else { { Movements(sessions) } },
    )
}

@Composable
private fun Movements(sessions: List<Session>) = Column(Modifier.padding(start = 60.dp, end = 18.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    sessions.flatMap { it.sets }.forEach { log ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(log.move.label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(log.counts(), color = gardenColors.inkSoft, style = MaterialTheme.typography.bodySmall.tabular)
        }
    }
}

/** One whole day: its plant, its medicine and everything that was done, with a way to put it right within a week. */
@Composable
fun DaySheet(model: AppModel, garden: Garden, day: Long, today: Long, dark: Boolean, onDay: (Long) -> Unit, onDismiss: () -> Unit) {
    // A dose can be older than the garden. Fixed while the sheet is open, so that every page keeps its place.
    val first = remember { minOf(garden.start ?: today, day, garden.entries.minOfOrNull { it.day } ?: today) }
    val pager = rememberPagerState((day - first).toInt()) { (maxOf(today + 1, day) - first + 1).toInt() }
    val scope = rememberCoroutineScope()
    val told = remember { longArrayOf(day) } // The day this sheet has turned to itself. Any other one was asked for from outside.
    val tell by rememberUpdatedState(onDay)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { told[0] = first + it; tell(told[0]) } }
    LaunchedEffect(day) { if (day != told[0]) { told[0] = day; pager.scrollToPage((day - first).toInt()) } }
    fun turn(by: Int) { scope.launch { pager.animateScrollToPage((pager.targetPage + by).coerceIn(0, pager.pageCount - 1)) } }
    Sheet(onDismiss, PaddingValues(bottom = 80.dp)) { // Room for the message, so that it never lies on the next row to check.
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(R.drawable.ic_previous, "전날", enabled = pager.currentPage > 0) { turn(-1) }
            Text(
                dayName(first + pager.currentPage, today, garden.dayStartsAt), Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
            )
            IconAction(R.drawable.ic_next, "다음 날", enabled = pager.currentPage < pager.pageCount - 1) { turn(1) }
        }
        // The room at the sides belongs to the page: with a content padding the pager would also be as high as the page before.
        HorizontalPager(pager, Modifier.animateContentSize(), verticalAlignment = Alignment.Top, key = { first + it }) {
            DayPage(model, garden, first + it, today, dark)
        }
    }
}

/** "어제, 1월 1일 금요일". In the small hours "today" would be read as the wrong day, so only the date is given. */
fun dayName(day: Long, today: Long, dayStartsAt: Int): String {
    val near = if (LocalDateTime.now(clock).hour < dayStartsAt) null else when (day - today) { -1L -> "어제"; 0L -> "오늘"; 1L -> "내일"; else -> null }
    val year = date(day).year.takeIf { today - day > 300 }
    return listOfNotNull(near?.plus(","), year?.let { "${it}년" }, longDate(day)).joinToString(" ")
}

@Composable
private fun DayPage(model: AppModel, garden: Garden, day: Long, today: Long, dark: Boolean) {
    val journey = remember(garden, today) { garden.journey(today) }
    val list = remember(garden, day, today) { dayList(garden, day, today) }
    val (title, line) = remember(garden, day, today) { dayLine(garden, journey, day, today) }
    val bloom = garden.bloomByDay[day]?.takeIf { it.open }
    val recent = day >= maxOf(today - EDITABLE_DAYS, journey.start)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).clip(MaterialTheme.shapes.medium)
                .then(if (bloom == null) Modifier else Modifier.clickable(onClickLabel = "꽃 자세히 보기") { model.look = Look.Flower(bloom.species) }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DayPicture(garden, journey, day, today, dark, Modifier.size(104.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (line != null) Text(line, Modifier.padding(top = 2.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (list.medicine.isNotEmpty()) Group(Modifier.padding(top = 16.dp)) {
            list.medicine.forEachIndexed { i, habit -> key(habit.id) { DoseRow(model, garden, habit, day, today, i, list.medicine.size) } }
        }
        val planned = if (recent) list.due else list.due + list.free
        if (planned.isNotEmpty()) Group(Modifier.padding(top = if (list.medicine.isEmpty()) 16.dp else 12.dp)) {
            planned.forEachIndexed { i, habit -> key(habit.id) { DoneRow(model, garden, habit, day, today, i, planned.size) } }
        }
        if (recent && list.free.isNotEmpty()) {
            SectionLabel(if (day == today) "오늘은 쉬어도 되는 것" else "계획에 없던 것")
            Group { list.free.forEachIndexed { i, habit -> key(habit.id) { DoneRow(model, garden, habit, day, today, i, list.free.size) } } }
        }
        if (day < today - EDITABLE_DAYS && day >= journey.start) Hint("일주일이 지난 날은 볼 수만 있어요.", Modifier.padding(top = 14.dp))
    }
}

/** The plant of one day under its own piece of sky, the same one that stands in the garden. */
@Composable
fun DayPicture(garden: Garden, journey: Journey, day: Long, today: Long, dark: Boolean, modifier: Modifier = Modifier) {
    val scene = remember(garden, day, today, dark) { sceneOf(garden, journey, seasonOf(day, journey.start), today, dark) }
    val plot = scene.plots.first { it.day == day }
    val back = day in journey.comebacks
    val growth = animateFloatAsState(plot.growth, spring(0.8f, 200f), label = "growth")
    val opening = animateFloatAsState(if (plot.open) 1f else 0f, tween(900, 200), label = "opening")
    val haptics = LocalHapticFeedback.current
    var open by remember { mutableStateOf(plot.open) }
    LaunchedEffect(plot.open) {
        if (plot.open && !open && day != today) haptics.performHapticFeedback(HapticFeedbackType.LongPress) // Today's flower is answered by the garden itself.
        open = plot.open
    }
    // Kept as a picture while the page is swiped.
    Canvas(modifier.clip(MaterialTheme.shapes.medium).graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        drawBackdrop(scene.look, if (day == today && !scene.sunUp) 0f else 1f, clouds = false)
        drawOval(scene.look.hills[1], Offset(-size.width * 0.5f, size.height * 0.62f), Size(size.width * 1.3f, size.height))
        drawOval(scene.look.hills[3], Offset(-size.width * 0.2f, size.height * 0.74f), Size(size.width * 1.7f, size.height))
        val foot = Offset(size.width / 2, size.height * 0.92f)
        if (plot.mark == Mark.ACTIVE || plot.mark == Mark.OPEN) drawPlant(plot.species, plot.variant, plantSeed(day), foot, size.height * 0.82f, growth.value.coerceIn(0f, 1f), opening.value, 0f, plot.rich)
        else drawMark(plot, Spot(foot, size.height), scene.look)
        if (back) drawButterfly(20, 0f, true, Offset(size.width * 0.17f, size.height * 0.24f), size.width * 0.075f)
    }
}
