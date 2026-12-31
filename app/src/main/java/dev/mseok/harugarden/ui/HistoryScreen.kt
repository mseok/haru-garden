package dev.mseok.harugarden.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Look
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.WIDE
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.EVERY_DAY
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Journey
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.Session
import dev.mseok.harugarden.data.journey
import dev.mseok.harugarden.data.mondayOf
import dev.mseok.harugarden.data.onWeekday
import dev.mseok.harugarden.data.sinceDayStart
import dev.mseok.harugarden.flora.FlowerTone
import dev.mseok.harugarden.flora.flowerTone
import dev.mseok.harugarden.workout.LadderId
import dev.mseok.harugarden.workout.SetLog
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Days that can still be filled in by hand. */
const val EDITABLE_DAYS = 7

// ---------------------------------------------------------------- what the records say

/** How often one habit was done: ever, and in the last four weeks. */
data class Count(val all: Int, val recent: Int)

/** All habits in one pass, because there are thousands of entries after a few years. */
fun counts(garden: Garden, today: Long): Map<Long, Count> {
    val all = HashMap<Long, IntArray>()
    for (entry in garden.entries) if (entry.level > 0) all.getOrPut(entry.habitId) { IntArray(2) }.let { it[0]++; if (entry.day > today - 28) it[1]++ }
    return all.mapValues { (_, n) -> Count(n[0], n[1]) }
}

/** One day in the patchwork: [tone] is the colour of its flower, [done] a day with something done but no flower. */
data class Patch(val day: Long, val tone: FlowerTone?, val done: Boolean, val before: Boolean)

/** Whole weeks up to today, at most half a year. A young garden gets fewer and therefore larger pieces. */
data class Patchwork(val weeks: Int, val patches: List<Patch>) {
    /** The first week that has the first of a month in it, with the number of that month. */
    val months: List<Pair<Int, Int>> = (0 until weeks).mapNotNull { week -> patches.getOrNull(week * 7)?.let { date(it.day + 6) }?.takeIf { it.dayOfMonth <= 7 }?.let { week to it.monthValue } }
}

fun patchwork(garden: Garden, journey: Journey, today: Long): Patchwork {
    val weeks = ((mondayOf(today) - mondayOf(journey.start)) / 7 + 1).toInt().coerceIn(13, 26)
    val first = mondayOf(today) - (weeks - 1) * 7
    return Patchwork(weeks, (first..today).map { day ->
        Patch(day, garden.bloomByDay[day]?.takeIf { it.open }?.let { flowerTone(it.species, it.variant) }, journey.marks[day] == Mark.ACTIVE, day < journey.start)
    })
}

/** What is known about one habit. [usual] is the middle of the recent times, in minutes after midnight, when there are enough of them. */
data class Facts(val all: Int, val recent: Int, val month: Int, val full: Int, val usual: Int?)

fun facts(entries: Collection<Entry>, today: Long, dayStartsAt: Int): Facts {
    val done = entries.filter { it.level > 0 }
    val recent = done.filter { it.day > today - 28 }
    val times = recent.filter { doneAt(it, dayStartsAt) != null }.map { sinceDayStart(time(it.at).toSecondOfDay() / 60, dayStartsAt) }.sorted()
    val month = date(today).withDayOfMonth(1).toEpochDay()
    return Facts(done.size, recent.size, done.count { it.day in month..today }, recent.count { it.level >= 2 }, if (times.size < 5) null else ((times[times.size / 2] + dayStartsAt * 60 + 2) / 5 * 5) % (24 * 60))
}

enum class Cell { DONE, TAKEN, NOT_TAKEN, UNSURE, /** Can still be filled in. */ FREE, /** Planned, without a record. Shown as nothing at all. */ BLANK, REST, OUTSIDE }

/** What one day was for one habit. */
fun cellOf(garden: Garden, habit: Habit, entry: Entry?, day: Long, today: Long, pauses: List<LongRange>): Cell = when {
    entry != null -> when (entry.dose) { null -> Cell.DONE; Dose.TAKEN -> Cell.TAKEN; Dose.NOT_TAKEN -> Cell.NOT_TAKEN; Dose.UNSURE -> Cell.UNSURE }
    day > today || !habit.activeOn(day) -> Cell.OUTSIDE
    habit.kind != Kind.MEDICATION && (pauses.any { day in it } || !onWeekday(habit.daysOn(day), day) || habit.kind == Kind.WORKOUT && day - 1 in garden.strengthDays) -> Cell.REST
    canEdit(garden, habit, day, today) -> Cell.FREE
    else -> Cell.BLANK
}

/** One family of movements over time, oldest first. */
data class Track(val ladder: LadderId, val steps: List<Pair<Long, SetLog>>)

fun tracks(sessions: List<Session>): List<Track> =
    sessions.flatMap { s -> s.sets.filter { it.reps.isNotEmpty() }.map { s.day to it } }.groupBy { it.second.ladder }.map { (ladder, steps) -> Track(ladder, steps.sortedBy { it.first }) }.sortedBy { it.ladder }

// ---------------------------------------------------------------- the tab

@Composable
fun HistoryScreen(model: AppModel, garden: Garden, today: Long, dark: Boolean, room: PaddingValues) {
    val journey = remember(garden, today) { garden.journey(today) }
    val counts = remember(garden, today) { counts(garden, today) }
    val (medicine, others) = remember(garden) { garden.habits.filter { it.archived == null }.partition { it.kind == Kind.MEDICATION } }
    val stopped = remember(garden) { garden.habits.filter { it.archived != null } }
    val story: LazyListScope.() -> Unit = {
        item("story") { Story(garden, journey) }
        if (journey.totalActive > 0) item("patches") { PatchworkCard(garden, journey, today) { model.look = Look.Day(it) } }
    }
    val habits: LazyListScope.() -> Unit = {
        val ladders = garden.ladders.isNotEmpty()
        val rows = others.size + if (ladders) 1 else 0
        if (medicine.size + rows > 0) item("label") { SectionLabel("습관별") }
        itemsIndexed(medicine, { _, it -> it.id }) { i, habit -> HabitLine(model, habit, counts[habit.id], i, medicine.size) }
        if (medicine.isNotEmpty() && rows > 0) item("gap") { Spacer(Modifier.height(8.dp)) }
        itemsIndexed(others, { _, it -> it.id }) { i, habit -> HabitLine(model, habit, counts[habit.id], i, rows) }
        if (ladders) item("ladders") {
            ListRow(
                "운동 사다리", index = rows - 1, count = rows, support = if (garden.sessions.isEmpty()) "동작마다 지금 어느 단계인지 봐요" else "운동 ${garden.sessions.size}번, 모두 ${garden.sessions.sumOf { it.minutes }}분",
                leading = { Icon(painterResource(R.drawable.ic_ladder), null, Modifier.size(28.dp), gardenColors.leaf) }, onClick = { model.open(Page.Ladders) }, trailing = { Next() },
            )
        }
        // Stopped habits come last. Their record stays readable, above all the one of a medicine.
        if (stopped.isNotEmpty()) item("stopped") { SectionLabel("그만둔 것") }
        itemsIndexed(stopped, { _, it -> it.id }) { i, habit -> HabitLine(model, habit, counts[habit.id], i, stopped.size) }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val gap = Arrangement.spacedBy(2.dp)
        if (maxWidth >= WIDE) Row {
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(16.dp, top + 16.dp, 8.dp, 24.dp), verticalArrangement = gap, content = story)
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(8.dp, top, 16.dp, room.calculateBottomPadding()), verticalArrangement = gap, content = habits)
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, top + 32.dp, 16.dp, room.calculateBottomPadding()), verticalArrangement = gap) { story(); habits() }
    }
}

/** What has come together so far. Three numbers in two sentences, and none of them can go down. */
@Composable
private fun Story(garden: Garden, journey: Journey) {
    val flowers = remember(garden) { garden.found().size }
    val colors = gardenColors
    Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 20.dp)) {
        Text(
            buildAnnotatedString {
                if (journey.totalActive == 0) append("첫 꽃이 피면\n여기에 모여요")
                else {
                    withStyle(SpanStyle(colors.leaf)) { append("${journey.totalActive}일") }
                    if (flowers == 0) append("을 가꿨어요") else {
                        append("을 가꿨고\n꽃 ")
                        withStyle(SpanStyle(colors.petal)) { append("${flowers}송이") }
                        append("를 만났어요")
                    }
                }
            },
            Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
        )
        val more = listOfNotNull(
            "최근 4주에는 ${journey.recentActive}일을 가꿨어요.".takeIf { journey.recentActive in 1..<journey.totalActive },
            "가장 길게 이어간 기록은 ${journey.best}일이에요.".takeIf { journey.best >= 3 && garden.flag(Prefs.SHOW_CHAIN) },
        )
        if (more.isNotEmpty()) Text(more.joinToString("\n"), Modifier.padding(top = 6.dp), colors.inkSoft, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun HabitLine(model: AppModel, habit: Habit, counted: Count?, index: Int, count: Int) {
    val medicine = habit.kind == Kind.MEDICATION
    val said = when {
        counted == null -> "아직 기록이 없어요"
        medicine -> "먹었다고 적은 날 ${counted.all}일"
        counted.recent > 0 -> "최근 4주 ${counted.recent}번 · 모두 ${counted.all}번"
        else -> "모두 ${counted.all}번"
    }
    ListRow(
        habit.name, index = index, count = count, support = if (habit.archived == null) said else "${shortDate(habit.archived)}에 그만뒀어요 · $said", icon = habit.icon,
        medicine = medicine, iconTint = if (medicine) medColors.med else if (habit.archived != null) gardenColors.inkSoft else gardenColors.leaf,
        onClick = { model.open(Page.Detail(habit.id)) }, clickLabel = "달력 보기", trailing = { Next() },
    )
}

// ---------------------------------------------------------------- the patchwork

/** How different two colours are in brightness, from 1 to 21. */
private fun contrast(a: Color, b: Color): Float = (maxOf(a.luminance(), b.luminance()) + 0.05f) / (minOf(a.luminance(), b.luminance()) + 0.05f)

private const val PIECE = 0.88f
private const val SMALL_PIECE = 0.42f

/** Every day with a flower is a full piece in its colour, a day with something done a small one. Holding a finger on it names the day, letting go opens it. */
@Composable
private fun PatchworkCard(garden: Garden, journey: Journey, today: Long, onDay: (Long) -> Unit) {
    val work = remember(garden, today) { patchwork(garden, journey, today) }
    var held by remember { mutableStateOf<Int?>(null) }
    var cursor by rememberSaveable(today) { mutableIntStateOf(work.patches.lastIndex) } // The day TalkBack is on.
    val colors = gardenColors
    val open by rememberUpdatedState(onDay)
    Column(Modifier.fillMaxWidth().background(colors.row, MaterialTheme.shapes.large).padding(16.dp)) {
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text("꽃 조각보", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            held?.let { work.patches.getOrNull(it) }?.let { Text(longDate(it.day), Modifier.clearAndSetSemantics {}, colors.ink, style = MaterialTheme.typography.labelLarge) }
        }
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelSmall.copy(color = colors.inkSoft)
        val names = remember(work, style) { work.months.map { (week, month) -> week to measurer.measure("${month}월", style) } }
        val wide = Modifier.align(Alignment.CenterHorizontally).widthIn(max = (work.weeks * 32).dp).fillMaxWidth()
        val nameHeight = with(LocalDensity.current) { style.lineHeight.toDp() } + 4.dp
        Canvas(wide.height(nameHeight)) {
            var free = 0f
            for ((week, name) in names) {
                val x = minOf(week * size.width / work.weeks, size.width - name.size.width)
                if (x < free) continue // Large letters: rather a missing name than two on top of each other.
                drawText(name, topLeft = Offset(x, 0f))
                free = x + name.size.width + 6.dp.toPx()
            }
        }
        val said = "꽃 조각보. 최근 ${work.weeks}주 동안 ${work.patches.count { it.done }}일을 가꿨고 꽃 ${work.patches.count { it.tone != null }}송이를 만났어요."
        Box(
            wide.aspectRatio(work.weeks / 7f)
                .clearAndSetSemantics {
                    contentDescription = said
                    stateDescription = work.patches.getOrNull(cursor)?.let { "${longDate(it.day)}, ${dayLine(garden, journey, it.day, today).first}" } ?: ""
                    // Like a slider with one step per day: the volume keys walk through the days.
                    progressBarRangeInfo = ProgressBarRangeInfo(cursor.toFloat(), 0f..work.patches.lastIndex.toFloat(), work.patches.size - 2)
                    setProgress { to -> to.roundToInt().coerceIn(work.patches.indices).let { next -> (next != cursor).also { cursor = next } } }
                    onClick("그날 보기") { work.patches.getOrNull(cursor)?.let { open(it.day) }; true }
                }
                .pointerInput(work) {
                    fun at(p: Offset): Int? = if (p.x < 0 || p.y < 0 || p.x >= size.width || p.y >= size.height) null else ((p.x / size.width * work.weeks).toInt() * 7 + (p.y / size.height * 7).toInt()).takeIf { it in work.patches.indices }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        held = at(down.position)
                        var mine = false
                        while (true) {
                            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (finger.changedToUp()) { held?.let { open(work.patches[it].day) }; break }
                            if (abs(finger.position.x - down.position.x) > viewConfiguration.touchSlop) mine = true
                            if (mine) finger.consume()
                            else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break // The list scrolls.
                            held = at(finger.position)
                        }
                        held = null
                    }
                },
        ) {
            // A finished picture: scrolling and holding a finger on it paint nothing again.
            Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) { drawPatches(work, colors) }
            Canvas(Modifier.fillMaxSize()) {
                val cell = size.width / work.weeks
                fun ring(index: Int, width: Float) = drawRoundRect(colors.ink, Offset(index / 7 * cell, index % 7 * cell) + Offset(width / 2, width / 2), Size(cell - width, cell - width), CornerRadius(cell * 0.28f), Stroke(width))
                ring(work.patches.lastIndex, 1.5f.dp.toPx())
                held?.let { ring(it, 2.5f.dp.toPx()) }
            }
        }
        Text("큰 조각은 그날 만난 꽃의 색이에요. 눌러서 그날을 볼 수 있어요.", Modifier.padding(top = 12.dp), colors.inkSoft, style = MaterialTheme.typography.bodySmall)
    }
}

private fun DrawScope.drawPatches(work: Patchwork, colors: GardenColors) {
    val cell = size.width / work.weeks
    work.patches.forEachIndexed { i, patch ->
        val middle = Offset((i / 7 + 0.5f) * cell, (i % 7 + 0.5f) * cell)
        fun piece(share: Float, color: Color, line: Stroke? = null) {
            val side = cell * share - (line?.width ?: 0f)
            drawRoundRect(color, middle - Offset(side / 2, side / 2), Size(side, side), CornerRadius(side * 0.27f), line ?: Fill)
        }
        when {
            patch.tone != null -> {
                val pale = patch.tone.main.luminance() > 0.7f
                piece(PIECE, patch.tone.main)
                if (contrast(patch.tone.main, colors.row) < 1.5f) piece(PIECE, if (colors.dark) colors.outline else patch.tone.edge.copy(alpha = 0.6f), Stroke(1.dp.toPx()))
                if (cell > 18.dp.toPx()) inset(middle.x - cell * 0.31f, middle.y - cell * 0.31f, size.width - middle.x - cell * 0.31f, size.height - middle.y - cell * 0.31f) {
                    drawBlossom(1f, colors, tick = false, petal = if (pale) patch.tone.edge.copy(alpha = 0.3f) else Color.White.copy(alpha = 0.34f))
                }
            }
            else -> {
                piece(PIECE, colors.sunk.copy(alpha = if (patch.before) 0.45f else 1f))
                if (patch.done) piece(SMALL_PIECE, colors.leaf.copy(alpha = 0.8f))
            }
        }
    }
}

// ---------------------------------------------------------------- one habit

/** One habit's calendar. A day that is tapped tells what it was below, and within the week it can be put right there. */
@Composable
fun HabitDetail(model: AppModel, garden: Garden, habit: Habit, today: Long, onEdit: () -> Unit, onClose: () -> Unit) {
    val medicine = habit.kind == Kind.MEDICATION
    val entries = remember(garden, habit.id) { garden.entries.filter { it.habitId == habit.id }.associateBy { it.day } }
    val facts = remember(entries, today) { facts(entries.values, today, garden.dayStartsAt) }
    var day by rememberSaveable { mutableLongStateOf(minOf(today, (habit.archived ?: today + 1) - 1)) }
    SubScreen(null, onClose, { if (habit.archived == null) IconAction(R.drawable.ic_edit, "고치기", onClick = onEdit) }) {
        Row(Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            HabitIcon(habit.icon, tint = if (medicine) medColors.med else gardenColors.leaf, size = 34.dp)
            Text(habit.name, Modifier.padding(start = 12.dp).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
        }
        Summary(garden, habit, facts)
        if (habit.archived != null) ListRow(
            "${shortDate(habit.archived)}에 목록에서 뺐어요", Modifier.padding(bottom = 12.dp), support = "다시 시작하면 쉬었던 날은 빠진 날로 치지 않아요.", wrap = true,
            trailing = { TextButton({ model.act { restart(habit) }; model.say("${josa(habit.name, "을", "를")} 다시 시작했어요", "되돌리기") { model.act { putBack(habit) } } }) { Text("다시 시작") } },
        )
        HabitCalendar(garden, habit, entries, day, today) { day = it }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dayName(day, today, garden.dayStartsAt), Modifier.weight(1f).padding(start = 6.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite }, gardenColors.inkSoft, style = MaterialTheme.typography.titleSmall)
            TextButton({ model.look = Look.Day(day) }) { Text("그날 모두 보기") }
        }
        key(day) { if (medicine) DoseRow(model, garden, habit, day, today) else DoneRow(model, garden, habit, day, today) }
        Hint(
            when {
                habit.archived != null -> "지난 기록은 볼 수만 있어요."
                medicine -> "최근 일주일은 고칠 수 있어요. 내가 적은 기록이라, 실제로 먹었는지는 약통으로 확인하는 게 정확해요."
                habit.kind == Kind.WORKOUT -> "운동은 끝까지 하거나 중간에 멈추면 저절로 적혀요."
                else -> "최근 일주일은 채우거나 지울 수 있어요."
            },
            Modifier.padding(top = 12.dp),
        )
        if (habit.kind == Kind.WORKOUT) Tracks(model, garden)
    }
}

@Composable
private fun Summary(garden: Garden, habit: Habit, facts: Facts) = Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp)) {
    val medicine = habit.kind == Kind.MEDICATION
    Text(
        when {
            facts.all == 0 -> "아직 기록이 없어요"
            facts.recent == 0 -> if (medicine) "모두 ${facts.all}일 먹었다고 적었어요" else "모두 ${facts.all}번 했어요"
            medicine -> "최근 4주에 ${facts.recent}일 먹었다고 적었어요"
            else -> "최근 4주에 ${facts.recent}번 했어요"
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    val more = listOfNotNull(
        "이번 달 ${facts.month}번".takeIf { facts.month > 0 },
        "모두 ${facts.all}번".takeIf { facts.recent in 1..<facts.all },
        "${garden.sessions.sumOf { it.minutes }}분".takeIf { habit.kind == Kind.WORKOUT && garden.sessions.isNotEmpty() },
        facts.usual?.let { "보통 %02d:%02d쯤".format(it / 60, it % 60) },
    )
    if (more.isNotEmpty()) Text(more.joinToString(" · "), Modifier.padding(top = 2.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium)
}

/**
 * The pages of a calendar, oldest first: whole months, and at the end the last four weeks, which are what is looked for
 * most, also on the second of a month. The current month gets its own page once it reaches further back than that.
 */
fun calendarPages(first: Long, today: Long): List<LongRange> {
    val recent = maxOf(today - 27, minOf(first, today - EDITABLE_DAYS))..today // A new habit has no empty weeks before it.
    var month = YearMonth.from(date(first))
    return buildList {
        while (month.atDay(1).toEpochDay().let { it < recent.first && it <= today }) { add(month.atDay(1).toEpochDay()..month.atEndOfMonth().toEpochDay()); month = month.plusMonths(1) }
        add(recent)
    }
}

/** The arrows and a swipe turn its pages. */
@Composable
private fun HabitCalendar(garden: Garden, habit: Habit, entries: Map<Long, Entry>, day: Long, today: Long, onDay: (Long) -> Unit) {
    val pages = remember(garden, habit.id, today) { calendarPages(minOf(habit.created, entries.keys.minOrNull() ?: today), today) }
    val pager = rememberPagerState(if (day in pages.last()) pages.lastIndex else pages.indexOfFirst { day in it }.coerceAtLeast(0)) { pages.size }
    val scope = rememberCoroutineScope()
    val colors = gardenColors
    fun turn(by: Int) { scope.launch { pager.animateScrollToPage((pager.targetPage + by).coerceIn(pages.indices)) } }
    Column(Modifier.fillMaxWidth().background(colors.row, MaterialTheme.shapes.large).padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val days = pages[pager.currentPage.coerceIn(pages.indices)]
            val done = remember(entries, days) { entries.values.count { it.level > 0 && it.day in days } }
            IconAction(R.drawable.ic_previous, "이전 달", enabled = pager.currentPage > 0) { turn(-1) }
            Text(
                (if (days == pages.last()) "최근 4주" else date(days.first).let { "${it.year}년 ${it.monthValue}월" }) + if (done > 0) " · ${done}번" else "",
                Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium.tabular, textAlign = TextAlign.Center,
            )
            IconAction(R.drawable.ic_next, "다음 달", enabled = pager.currentPage < pages.lastIndex) { turn(1) }
        }
        Row(Modifier.padding(horizontal = 8.dp).clearAndSetSemantics {}) { WEEKDAYS.forEach { Text(it, Modifier.weight(1f), colors.inkSoft, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center) } }
        // The room at the sides belongs to the page: with a content padding the pager would also be as high as the page before.
        HorizontalPager(pager, Modifier.animateContentSize(), verticalAlignment = Alignment.Top) { page -> CalendarPage(garden, habit, entries, pages[page], day, today, onDay) }
        Legend(garden, habit, remember(entries) { entries.values.any { it.level >= 2 } })
    }
}

/** Whole weeks around [days]. The days beyond them can be seen and tapped, but step back. */
@Composable
private fun CalendarPage(garden: Garden, habit: Habit, entries: Map<Long, Entry>, days: LongRange, chosen: Long, today: Long, onDay: (Long) -> Unit) {
    val from = mondayOf(days.first)
    val cells = remember(garden, habit, days, today) { garden.pauses.let { pauses -> (from..mondayOf(days.last) + 6).map { cellOf(garden, habit, entries[it], it, today, pauses) } } }
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp).selectableGroup()) {
        cells.chunked(7).forEachIndexed { week, row ->
            Row {
                row.forEachIndexed { i, cell ->
                    val day = from + week * 7 + i
                    DayCell(garden, habit, entries[day], cell, day, day == chosen, today, day in days || day > today, onDay)
                }
            }
        }
    }
}

@Composable
private fun RowScope.DayCell(garden: Garden, habit: Habit, entry: Entry?, cell: Cell, day: Long, chosen: Boolean, today: Long, within: Boolean, onDay: (Long) -> Unit) {
    val colors = gardenColors
    val med = medColors
    val medicine = habit.kind == Kind.MEDICATION
    val open = day <= today && (cell != Cell.OUTSIDE || canEdit(garden, habit, day, today))
    val roomy = LocalDensity.current.fontScale < 1.3f // Otherwise the words no longer fit under the number; they stand in the row below.
    val said = when (cell) {
        Cell.REST -> "쉬는 날"
        Cell.OUTSIDE -> "기록이 없어요"
        else -> if (medicine) doseLine(entry) else if (entry == null) "기록이 없어요" else (doneAt(entry, garden.dayStartsAt)?.let { "${it}에 " } ?: "") + "했어요"
    }
    Column(
        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (chosen) (if (medicine) med.medSoft else colors.leafSoft) else Color.Transparent)
            .then(if (open) Modifier.selectable(chosen, role = Role.Button) { onDay(day) } else Modifier)
            .clearAndSetSemantics { if (open) { contentDescription = longDate(day); stateDescription = said; selected = chosen; onClick("이날 보기") { onDay(day); true } } }
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val number = MaterialTheme.typography.titleSmall.tabular
        val fits = with(LocalDensity.current) { minOf(number.fontSize.toPx(), 19.dp.toPx()).toSp() } // It has to stay inside its flower.
        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize().alpha(if (within) 1f else 0.4f)) { drawDay(cell, medicine, (entry?.level ?: 0) >= 2, day == today, colors, med) }
            Text(
                "${date(day).dayOfMonth}", fontSize = fits, style = number,
                color = when { cell == Cell.DONE && within -> colors.onPetal; cell == Cell.TAKEN && within -> med.onMed; cell == Cell.OUTSIDE -> colors.inkSoft.copy(alpha = 0.6f); cell == Cell.REST -> colors.inkSoft; else -> colors.ink },
            )
        }
        if (medicine && roomy) Text(
            when (cell) { Cell.TAKEN -> if (entry!!.at > 0) clock(entry.at) else "먹음"; Cell.NOT_TAKEN -> "안 먹음"; Cell.UNSURE -> "모름"; else -> "" },
            color = if (chosen) med.onMedSoft else colors.inkSoft, style = MaterialTheme.typography.labelSmall.tabular, maxLines = 1, softWrap = false,
        )
    }
}

/** Behind the number: a flower for what was done, a blue disc for medicine, a quiet disc for a day off, an empty flower where one can still be put. */
private fun DrawScope.drawDay(cell: Cell, medicine: Boolean, full: Boolean, isToday: Boolean, colors: GardenColors, med: MedColors) {
    val r = size.minDimension * 0.42f
    fun blossom(fill: Float) = inset(size.minDimension * 0.03f) { drawBlossom(fill, colors, extra = full, tick = false) }
    fun ring(color: Color, effect: PathEffect? = null) = drawCircle(color, r, style = Stroke(1.5f.dp.toPx(), pathEffect = effect))
    when (cell) {
        Cell.DONE -> blossom(1f)
        Cell.FREE -> if (medicine) ring(colors.outline) else blossom(0f)
        Cell.TAKEN -> drawCircle(med.med, r)
        Cell.NOT_TAKEN -> { drawCircle(med.medSoft, r); ring(med.med) }
        Cell.UNSURE -> { drawCircle(med.medSoft, r); ring(med.med, PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))) }
        Cell.REST -> drawCircle(if (colors.dark) colors.line else colors.sunk, r * 0.86f)
        Cell.BLANK, Cell.OUTSIDE -> Unit
    }
    if (isToday) drawCircle(colors.ink, 2.5f.dp.toPx(), Offset(center.x, 1.dp.toPx()))
}

/** Only what this calendar can really show. The one of a medicine says it in words already. */
@Composable
private fun Legend(garden: Garden, habit: Habit, full: Boolean) {
    if (habit.kind == Kind.MEDICATION) return
    val colors = gardenColors
    val med = medColors
    val signs = listOfNotNull(
        Triple(Cell.DONE, false, "했어요"),
        Triple(Cell.DONE, true, if (habit.kind == Kind.WORKOUT) "끝까지 했어요" else "카드를 다 봤어요").takeIf { full },
        Triple(Cell.REST, false, "쉬는 날").takeIf { habit.kind == Kind.WORKOUT || habit.days != EVERY_DAY || habit.pastDays.isNotEmpty() || garden.pauses.isNotEmpty() },
        Triple(Cell.FREE, false, "채울 수 있어요").takeIf { habit.kind != Kind.WORKOUT && habit.archived == null },
    )
    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp).clearAndSetSemantics {}, Arrangement.spacedBy(14.dp), Arrangement.spacedBy(4.dp)) {
        signs.forEach { (cell, more, text) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(16.dp)) { drawDay(cell, false, more, false, colors, med) }
                Text(text, Modifier.padding(start = 5.dp), colors.inkSoft, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private const val BARS = 12
private val BAR = 6.dp
private val BAR_GAP = 3.dp

/** Every family of movements with one bar per workout, and all of its numbers when it is tapped. */
@Composable
private fun Tracks(model: AppModel, garden: Garden) {
    val tracks = remember(garden) { tracks(garden.sessions) }
    if (tracks.isEmpty()) return
    SectionLabel("동작별로 보면")
    Group {
        tracks.forEachIndexed { i, track -> key(track.ladder) { TrackRow(track, i, tracks.size + 1) } }
        ListRow(
            "운동 사다리", index = tracks.size, count = tracks.size + 1, support = "다음 단계를 보고 직접 바꿔요", minHeight = 60.dp,
            onClick = { model.open(Page.Ladders) }, trailing = { Next() },
        )
    }
    Hint("막대 하나가 운동 한 번이고, 높이는 한 세트에 한 횟수예요. 연한 막대는 그 전에 하던 동작이에요.", Modifier.padding(top = 12.dp))
}

@Composable
private fun TrackRow(track: Track, index: Int, count: Int) {
    var open by rememberSaveable { mutableStateOf(false) }
    val colors = gardenColors
    val bars = remember(track) { track.steps.takeLast(BARS).map { (_, log) -> log.move to log.reps.average().toFloat() } }
    val (day, log) = track.steps.last()
    val most = bars.maxOf { it.second }.coerceAtLeast(1f)
    ListRow(
        log.move.label, Modifier.semantics { stateDescription = if (open) "펼침" else "접힘" }, index, count, "${track.ladder.label} · ${shortDate(day)} ${log.counts()}",
        onClick = { open = !open }, clickLabel = if (open) "접기" else "지난 횟수 보기", wrap = true,
        trailing = {
            Canvas(Modifier.padding(end = 12.dp).size((BAR + BAR_GAP) * BARS - BAR_GAP, 36.dp)) {
                bars.forEachIndexed { i, (move, reps) ->
                    val height = maxOf(size.height * reps / most, 3.dp.toPx())
                    val left = (BAR + BAR_GAP).toPx() * (i + BARS - bars.size)
                    val round = CornerRadius(2.5f.dp.toPx())
                    drawPath(Path().apply { addRoundRect(RoundRect(Rect(left, size.height - height, left + BAR.toPx(), size.height), topLeft = round, topRight = round)) }, colors.leaf, alpha = if (move == log.move) 1f else 0.35f)
                }
            }
        },
        below = if (!open) null else {
            {
                Column(Modifier.padding(start = 16.dp, end = 18.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    track.steps.takeLast(BARS).asReversed().forEach { (day, log) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("${shortDate(day)} ${log.move.label}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Text(log.counts(), color = colors.inkSoft, style = MaterialTheme.typography.bodySmall.tabular)
                        }
                    }
                }
            }
        },
    )
}
