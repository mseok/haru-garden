package dev.mseok.harugarden.ui

import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Look
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.Bloom
import dev.mseok.harugarden.data.Dose
import dev.mseok.harugarden.data.Entry
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Journey
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Mark
import dev.mseok.harugarden.data.Prefs
import dev.mseok.harugarden.data.clock
import dev.mseok.harugarden.data.mondayOf
import dev.mseok.harugarden.data.seasonOf
import dev.mseok.harugarden.data.seasonStart
import dev.mseok.harugarden.data.sinceDayStart
import dev.mseok.harugarden.data.unannouncedRest
import dev.mseok.harugarden.flora.Flora
import dev.mseok.harugarden.system.Anki
import dev.mseok.harugarden.system.AnkiStatus
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TodayScreen(model: AppModel, garden: Garden, today: Long, dark: Boolean, wide: Boolean, room: PaddingValues) {
    val journey = remember(garden, today) { garden.journey(today) }
    val scene = remember(garden, today, dark) { sceneOf(garden, journey, seasonOf(today, journey.start), today, dark) }
    val celebration by model.celebration.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var burst by remember { mutableIntStateOf(0) }
    LaunchedEffect(celebration?.id) {
        val now = celebration?.takeIf { it.id != model.lastCelebrated } ?: return@LaunchedEffect
        model.lastCelebrated = now.id
        if (now.marked.opened == null && !now.marked.comeback) return@LaunchedEffect // The check itself was felt on the tap.
        delay(250) // First the blossom in the row fills, then the plant answers.
        if (now.marked.opened != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        burst = now.id
    }
    // The small hours change what is asked and explained, also when the app was last open before midnight.
    var now by remember(garden, today) { mutableStateOf(LocalDateTime.now(clock)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = LocalDateTime.now(clock) }
    val onDay = { day: Long -> model.look = Look.Day(day) }
    val header = remember { mutableIntStateOf(0) } // Measured before the scene, which keeps today's plant below it.
    val view: @Composable (Modifier, Dp) -> Unit = { modifier, under ->
        Box(modifier) {
            SceneHeader(model, garden, journey, now.hour, scene.look.ink, Modifier.zIndex(1f).onSizeChanged { header.intValue = it.height })
            GardenScene(scene, Modifier.fillMaxSize(), celebrate = burst, description = describe(journey, scene), sky = { header.intValue }, soil = under + 44.dp, onDay = onDay)
            WeekButtons(scene, Modifier.align(Alignment.BottomCenter).padding(bottom = under), onDay)
        }
    }
    if (wide) Row(Modifier.fillMaxSize()) {
        view(Modifier.weight(1f).fillMaxHeight(), 16.dp)
        TodayList(model, garden, journey, today, now, room, Modifier.weight(1f).fillMaxHeight().statusBarsPadding())
    } else BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = (maxHeight * 0.46f).coerceIn(300.dp, 420.dp)
        view(Modifier.fillMaxWidth().height(height), OVERLAP + 4.dp)
        TodayList(
            model, garden, journey, today, now, room,
            Modifier.padding(top = height - OVERLAP).fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(gardenColors.page),
        )
    }
}

/** How far the list reaches up over the garden. */
private val OVERLAP = 26.dp

private fun describe(journey: Journey, scene: Scene): String {
    val flowers = scene.plots.count { it.open && it.day > journey.today - 7 }
    val now = scene.plots.find { it.day == scene.today }
    return "정원. 최근 7일 동안 꽃 ${flowers}송이가 피었어요. " + when { now == null -> ""; now.open -> "오늘 꽃이 피었어요."; now.growth > 0.2f -> "오늘 식물이 자라는 중이에요."; else -> "오늘 식물은 새싹이에요." }
}

private const val UMBRELLAS = "우산은 매주 두 개예요. 아무것도 못 한 날에 저절로 펴져서 이어온 날수를 지켜줘요."

@Composable
private fun SceneHeader(model: AppModel, garden: Garden, journey: Journey, hour: Int, ink: Color, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalContentColor provides ink) {
        Row(modifier.statusBarsPadding().fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(longDate(journey.today), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                Row(Modifier.heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        // Before the new day starts, the date above looks wrong unless it is explained.
                        if (hour < garden.dayStartsAt) "새벽 ${garden.dayStartsAt}시까지는 ${weekday(journey.today)}요일이에요" else soFar(garden, journey),
                        Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall,
                    )
                    if (garden.flag(Prefs.SHOW_CHAIN) && journey.chain > 0) Row(
                        Modifier.clip(CircleShape).clickable(onClickLabel = "우산 설명 보기") { model.say(UMBRELLAS) }.clearAndSetSemantics { contentDescription = "이번 주에 남은 우산 ${journey.shieldsLeft}개"; onClick("우산 설명 보기") { model.say(UMBRELLAS); true } }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) { repeat(2) { Umbrella(it < journey.shieldsLeft, ink = ink) } }
                }
            }
            IconAction(R.drawable.ic_settings, "설정", Modifier.offset(y = (-6).dp)) { model.open(Page.Settings) }
        }
    }
}

/** A chain that ended is never mentioned; the total takes its place. */
private fun soFar(garden: Garden, journey: Journey): String = when {
    journey.totalActive == 0 -> "첫 씨앗을 심었어요"
    // Otherwise four weeks of flowers seem to have vanished overnight.
    seasonOf(journey.today, journey.start).let { it > 0 && seasonStart(it, journey.start) == journey.today } -> "새 정원이에요. 지난 정원은 정원 탭에 있어요"
    garden.flag(Prefs.SHOW_CHAIN) && journey.chain >= 2 -> "${journey.chain}일째 이어가는 중"
    else -> "지금까지 ${journey.totalActive}일 가꿨어요"
}

/** The sentence above the list: how much is left until the flower opens, and then which one it was. */
fun headline(due: Int, done: Int, opened: String?, paused: Boolean, stopped: Boolean): String = when {
    opened != null -> "${josa(opened, "을", "를")} 만났어요"
    paused -> "쉬어가는 중이에요"
    due == 0 -> "오늘은 쉬는 날이에요"
    stopped && done == 0 -> "할 수 있는 것부터 해요"
    done == 0 -> if (due == 1) "하나만 하면 꽃이 펴요" else "${things(due)}를 하면 꽃이 펴요"
    due - done == 1 -> "하나만 더 하면 꽃이 펴요"
    else -> "${things(due - done)}를 더 하면 꽃이 펴요"
}

@Composable
private fun TodayList(model: AppModel, garden: Garden, journey: Journey, today: Long, now: LocalDateTime, room: PaddingValues, modifier: Modifier) {
    val context = LocalContext.current
    val anki by model.anki.collectAsStateWithLifecycle()
    val medicine = garden.habits.filter { it.kind == Kind.MEDICATION && it.activeOn(today) }
    val pause = garden.pauses.find { today in it }
    val due = if (pause != null) emptyList() else garden.due(today)
    val off = garden.habits.filter { it.kind != Kind.MEDICATION && it.activeOn(today) && due.none { d -> d.id == it.id } }
    val bloom = garden.bloomByDay[today]?.takeIf { it.open }
    val askAnki = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        model.refresh()
        // After two refusals Android no longer asks, and the row should still lead somewhere.
        if (!granted) Anki.open(context)
    }
    val (trouble, fix) = rememberTrouble(garden)
    val unheard = trouble?.takeIf { (it == Trouble.OFF || it == Trouble.LATE) && garden.habits.any { habit -> habit.reminder != null && habit.activeOn(today) } }
    val openAnki = { if (anki == AnkiStatus.NeedsPermission) askAnki.launch(Anki.PERMISSION) else Anki.open(context) }

    // Asked once for the same empty days, however long they go on. AnkiDroid may have checked today already.
    val rest = remember(garden, today) { unannouncedRest(journey)?.takeIf { pause == null && (garden.prefs[Prefs.REST_ASKED]?.toLongOrNull() ?: 0) <= it.first } }
    val comeback = today in journey.comebacks
    val list = rememberLazyListState()
    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = room.calculateBottomPadding()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (unheard != null) item("unheard") { TroubleRow(unheard, fix, modifier = Modifier.padding(bottom = 10.dp)) } // A silent medicine reminder comes before everything.
            itemsIndexed(medicine, { _, it -> "m${it.id}" }) { i, habit -> MedicineRow(model, garden, journey, habit, today, now, i, medicine.size) }
            if (rest != null) item("rest") { RestQuestion(model, garden, rest, today) }
            item("headline") {
                Headline(model, bloom, if (due.isEmpty() && off.isEmpty() && bloom == null && pause == null) "습관을 더하면 꽃이 펴요" else headline(due.size, due.count { garden.entry(it.id, today) != null }, bloom?.let { Flora.species[it.species].name }, pause != null, garden.stoppedOn != null))
            }
            if (pause != null) item("paused") {
                ListRow("${shortDate(pause.last)}까지 쉬어가요", support = "약 말고는 아무것도 묻지 않을게요. 정원은 그대로 있어요.", wrap = true, trailing = { TextButton({ val before = garden.pauses; model.act { resume(today) }; model.say("오늘부터 다시 시작해요", "되돌리기") { model.act { setPauses(before) } } }) { Text("다시 시작") } })
            } else if (due.isEmpty() && off.isNotEmpty()) item("free") {
                if (bloom != null) Met(model, garden, bloom, comeback)
                else Text("하고 싶은 걸 하나만 해도 꽃이 펴요.", Modifier.padding(start = 6.dp, end = 6.dp, bottom = 8.dp), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium)
            }
            itemsIndexed(due, { _, it -> it.id }) { i, habit -> HabitRow(model, garden, habit, anki, today, i, due.size, openAnki) }
            // Below the rows: above them it would push them away from the finger that has just checked the last one.
            if (due.isNotEmpty() || off.isEmpty()) item("met") {
                AnimatedContent(bloom, Modifier.fillMaxWidth(), { fadeIn(tween(210, 90)).togetherWith(fadeOut(tween(90))) }, label = "met") { if (it != null) Met(model, garden, it, comeback, Modifier.padding(top = 10.dp)) }
            }
            if (pause == null && rest == null) item("ask") { OneQuestion(model, garden, journey, today) }
            if (off.isNotEmpty()) {
                item("off") { SectionLabel("오늘은 쉬어도 되는 것") }
                itemsIndexed(off, { _, it -> it.id }) { i, habit -> HabitRow(model, garden, habit, anki, today, i, off.size, openAnki, resting = true) }
            }
            item("more") {
                Row(Modifier.padding(top = 8.dp)) {
                    TextButton({ model.open(Page.Edit(null)) }) { Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("습관 더하기") }
                    TextButton({ model.open(Page.Habits) }) { Text("순서와 알림") }
                }
            }
        }
        SkyEdge { list.canScrollBackward }
    }
}

@Composable
private fun Headline(model: AppModel, bloom: Bloom?, text: String) {
    AnimatedContent(text to bloom, Modifier.fillMaxWidth(), { fadeIn(tween(210, 90)).togetherWith(fadeOut(tween(90))) }, label = "headline") { (words, flower) ->
        Text(
            words,
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).then(if (flower == null) Modifier else Modifier.clickable(onClickLabel = "꽃 자세히 보기") { model.look = Look.Flower(flower.species) })
                .padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 12.dp).semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 24.sp, lineHeight = 32.sp),
        )
    }
}

/** What there is to say about today's flower, and how far its group has come. */
@Composable
private fun Met(model: AppModel, garden: Garden, flower: Bloom, comeback: Boolean, modifier: Modifier = Modifier) {
    val set = Flora.species[flower.species].set
    val met = remember(garden, flower) { garden.found().filter { Flora.species[it.species].set == set && it.variant == flower.variant } }
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "꽃 자세히 보기") { model.look = Look.Flower(flower.species) }.padding(horizontal = 6.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(if (comeback) "다시 왔네요. 금빛 나비가 정원에 찾아왔어요." else metLine(flower, met), Modifier.weight(1f), gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium)
        Tag("${Flora.setNames[set]} ${met.distinctBy { it.species }.size}/12")
    }
}

/** One line about the flower: that it was the last of its group, or that it came back in a new colour. [met] is its group in its colour. */
fun metLine(flower: Bloom, met: List<Bloom>): String {
    val species = Flora.species[flower.species]
    val last = met.distinctBy { it.species }.size == 12 && met.count { it.species == flower.species } == 1
    return when {
        last && species.set < Flora.setNames.lastIndex -> "${Flora.setNames[species.set]} 12종을 모두 만났어요. 다음은 ${Flora.setNames[species.set + 1]} 꽃이에요."
        last && flower.variant < COLOURS.lastIndex -> "48종을 모두 만났어요. 다음은 ${COLOURS[flower.variant + 1]}이에요."
        flower.variant > 0 -> "${COLOURS[flower.variant]}으로 다시 만났어요. ${species.line}"
        else -> species.line
    }
}

@Composable
private fun RestQuestion(model: AppModel, garden: Garden, rest: LongRange, today: Long) = ListRow(
    "${spanText(rest)} 쉬었나요?", Modifier.padding(top = 12.dp), support = "그랬다면 쉰 날로 적어둘게요.", wrap = true,
    trailing = {
        TextButton({ model.setPref(Prefs.REST_ASKED, "$today") }) { Text("아니에요") }
        TextButton({
            val before = garden.pauses
            model.act { setPauses((before + listOf(rest)).sortedBy { it.first }) }
            model.say("${spanText(rest)} 쉰 날로 적었어요", "되돌리기") { model.act { setPauses(before) } }
        }) { Text("쉬었어요") }
    },
)

@Composable
private fun MedicineRow(model: AppModel, garden: Garden, journey: Journey, habit: Habit, today: Long, now: LocalDateTime, index: Int, count: Int) {
    val med = medColors
    val entry = garden.entry(habit.id, today)
    val next = garden.entry(habit.id, today + 1)
    val smallHours = now.hour < garden.dayStartsAt
    val passed = sinceDayStart(now.hour * 60 + now.minute, garden.dayStartsAt) > (habit.reminder?.let { sinceDayStart(it, garden.dayStartsAt) } ?: 0)
    val correct = { day: Long -> model.question = DoseQuestion.Correct(habit, day) }
    val missingYesterday = habit.activeOn(today - 1) && today - 1 >= journey.start && garden.entry(habit.id, today - 1) == null
    val lines: List<Pair<String, (() -> Unit)?>> = listOfNotNull(
        // Once the time has passed it may be unclear whether the pill was taken, and "taken" must not be the only answer.
        ("안 먹었거나 기억이 안 나요" to { correct(today) }).takeIf { entry == null && next == null && passed },
        // The pill before an early flight belongs to the day that has not started yet.
        ("${weekday(today + 1)}요일 약(${shortDate(today + 1)})을 벌써 먹었어요" to { model.dose(habit, today + 1, Dose.TAKEN); Unit }).takeIf { smallHours && entry != null && next == null },
        // Saying that the coming day's dose is recorded prevents taking it again.
        ("${weekday(today + 1)}요일 약은 ${if ((next?.at ?: 0) > 0) "${clock(next!!.at)}에 " else ""}이미 먹었다고 적었어요" to null).takeIf { next?.dose == Dose.TAKEN },
        ("${if (smallHours) "${weekday(today - 1)}요일 약(${shortDate(today - 1)})은" else "어제는"} 기록이 없어요. 적어둘까요?" to { correct(today - 1) }).takeIf { missingYesterday },
    )
    ListRow(
        habit.name, index = index, count = count, icon = habit.icon, medicine = true, minHeight = if (lines.isEmpty()) 76.dp else 68.dp, wrap = entry == null,
        support = when (entry?.dose) {
            Dose.TAKEN -> "오늘 먹었어요"
            Dose.NOT_TAKEN -> "안 먹은 것으로 적었어요"
            Dose.UNSURE -> "먹었는지 잘 모르겠다고 적었어요"
            null -> habit.anchor.ifBlank { "아직 오늘 기록이 없어요" }
        },
        onClick = { correct(today) }, clickLabel = "기록 고치기", onLongClick = { model.open(Page.Detail(habit.id)) }, longClickLabel = "지난 기록 보기",
        trailing = {
            when (entry?.dose) {
                null -> SmallButton("먹었어요", Modifier.padding(end = 6.dp).heightIn(min = 52.dp), med.med, med.onMed) { model.take(habit) }
                Dose.TAKEN -> {
                    if (entry.at > 0) Text(clock(entry.at), style = MaterialTheme.typography.headlineSmall)
                    MedTick(Modifier.padding(start = 10.dp, end = 10.dp))
                }
                else -> Text("고치기", Modifier.padding(end = 12.dp), med.med, style = MaterialTheme.typography.labelLarge)
            }
        },
        below = if (lines.isEmpty()) null else {
            {
                lines.forEach { (text, action) ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(if (action == null) Modifier else Modifier.clickable(onClick = action)).padding(start = 60.dp, end = 12.dp), Alignment.CenterStart) {
                        Text(text, Modifier.padding(vertical = 6.dp), if (action == null) med.onMedSoft else med.med, style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        },
    )
}

@Composable
private fun HabitRow(model: AppModel, garden: Garden, habit: Habit, anki: AnkiStatus?, today: Long, index: Int, count: Int, openAnki: () -> Unit, resting: Boolean = false) {
    val entry = garden.entry(habit.id, today)
    val status = anki.takeIf { habit.kind == Kind.ANKI }
    val linked = status != null && status != AnkiStatus.Missing
    val start: () -> Unit = { model.open(Page.Workout) }
    val unfinished = habit.kind == Kind.WORKOUT && remember(garden) { garden.interrupted() } != null
    val day: () -> Unit = { model.look = Look.Day(today) }
    val check: () -> Unit = { model.check(habit) }
    // The largest target does what is done most: check, or go where the work is.
    val (tap, label) = when {
        habit.kind == Kind.WORKOUT && entry == null -> start to "운동 열기"
        linked && (entry == null || (status as? AnkiStatus.Ready)?.due != 0) -> openAnki to "AnkiDroid 열기"
        entry != null -> day to "오늘 한 것 보기"
        else -> check to "체크"
    }
    ListRow(
        habit.name, index = index, count = count, icon = habit.icon, iconTint = if (resting && entry == null) gardenColors.inkSoft else gardenColors.leaf,
        support = if (unfinished) "하다 만 운동이 있어요" else subtitle(garden, habit, entry, status, today, resting),
        onClick = tap, clickLabel = label, onLongClick = { model.open(Page.Detail(habit.id)) }, longClickLabel = "지난 기록 보기", wrap = habit.kind == Kind.WORKOUT && entry == null,
        trailing = {
            if (habit.kind == Kind.WORKOUT && entry == null) {
                if (unfinished) SmallButton("이어하기", Modifier.padding(end = 10.dp), onClick = start)
                else if (resting) TextButton(start) { Text("열기") } else SmallButton("시작", Modifier.padding(end = 10.dp), onClick = start)
            } else BlossomCheck(entry != null, "${habit.name} 체크", { if (it) model.check(habit) else model.uncheck(habit) }, extra = (entry?.level ?: 0) >= 2, enabled = habit.kind != Kind.WORKOUT)
        },
    )
}

private fun subtitle(garden: Garden, habit: Habit, entry: Entry?, anki: AnkiStatus?, today: Long, resting: Boolean): String = when {
    habit.kind == Kind.ANKI && anki is AnkiStatus.Ready -> when {
        anki.reviewed == 0 && anki.due == 0 -> if (entry == null) "오늘은 볼 카드가 없어요. 꽃을 눌러 체크해 주세요" else "오늘은 볼 카드가 없어요"
        anki.due == 0 -> "${anki.reviewed}장 보고 다 끝냈어요"
        anki.reviewed == 0 -> "오늘 카드 ${anki.due}장" + if (anki.due > habit.minCards) " · ${habit.minCards}장이면 충분해요" else ""
        anki.reviewed < habit.minCards -> "${anki.reviewed}장 봤어요 · ${minOf(habit.minCards - anki.reviewed, anki.due)}장 더 보면 체크돼요"
        else -> "${anki.reviewed}장 봤어요 · ${anki.due}장 남음"
    }
    habit.kind == Kind.ANKI && anki == AnkiStatus.NeedsPermission && entry == null -> "눌러서 AnkiDroid와 연결하면 저절로 체크돼요"
    habit.kind == Kind.ANKI && anki == AnkiStatus.Missing && entry == null -> "AnkiDroid가 없어서 직접 체크해요"
    habit.kind == Kind.ANKI && anki == AnkiStatus.Silent && entry == null -> "AnkiDroid에서 답이 없어요. 직접 체크해도 돼요"
    entry != null && habit.kind == Kind.WORKOUT -> if (entry.level >= 2) "오늘 운동 끝. 근육이 자라는 시간이에요" else "짧게라도 했어요"
    habit.kind == Kind.WORKOUT && garden.stoppedOn != null -> "의사에게 확인받을 때까지 쉬어요"
    habit.kind == Kind.WORKOUT && today - 1 in garden.strengthDays -> "어제 운동해서 오늘은 쉬는 날"
    habit.kind == Kind.WORKOUT && resting -> "쉬는 날. 하고 싶으면 해도 돼요"
    habit.kind == Kind.WORKOUT -> "짧게 해도 오늘 운동으로 쳐요"
    entry != null && entry.at > 0 -> "${clock(entry.at)}에 했어요"
    entry != null -> "했어요"
    else -> habit.anchor.ifBlank { habit.reminder?.let { "${minuteOfDay(it)} 알림" } ?: "하루 중 아무 때나" }
}

/** Whatever the app would like to know. Never more than one thing at a time, and each one only once. */
@Composable
private fun OneQuestion(model: AppModel, garden: Garden, journey: Journey, today: Long) {
    val yesterday = today - 1
    val open = if (yesterday < journey.start || garden.prefs["yesterdayAsked"] == "$today" || garden.pauses.any { yesterday in it }) emptyList()
    else garden.due(yesterday).filter { garden.entry(it.id, yesterday) == null && it.kind != Kind.WORKOUT }
    val monday = mondayOf(today) - 7
    val gap = Modifier.padding(top = 12.dp)
    when {
        open.isNotEmpty() -> ListRow(
            "어제 빈칸이 있어요", gap, support = open.joinToString { it.name } + ". 했다면 채워 주세요.", wrap = true, onClick = { model.look = Look.Day(yesterday) }, clickLabel = "어제 채우기",
            trailing = { TextButton({ model.setPref("yesterdayAsked", "$today") }) { Text("없어요") }; TextButton({ model.look = Look.Day(yesterday) }) { Text("채우기") } },
        )
        (monday..monday + 6).any { garden.activeOn(it) > 0 } && Prefs.FUN + monday !in garden.prefs -> LastWeek(model, garden, journey, today, monday, gap)
        garden.prefs[Prefs.EVENING] == null && garden.prefs[Prefs.EVENING_ASKED] == null && journey.totalActive >= 3 -> ListRow(
            "저녁 9시에 한 번 물어볼까요?", gap, support = "그날 안 적은 게 있을 때만 알려드려요.", wrap = true,
            trailing = { TextButton({ model.setPref(Prefs.EVENING_ASKED, "$today") }) { Text("괜찮아요") }; TextButton({ model.setPref(Prefs.EVENING, "${21 * 60}"); model.say("저녁 9시에 물어볼게요", "되돌리기") { model.setPref(Prefs.EVENING, "off") } }) { Text("좋아요") } },
        )
    }
}

/** The first days of a week: last week in one line, and whether it was fun. The answers help decide what to switch off. */
@Composable
private fun LastWeek(model: AppModel, garden: Garden, journey: Journey, today: Long, monday: Long, modifier: Modifier) {
    val flowers = garden.found().count { it.day in monday..monday + 6 }
    val saved = journey.savedShields[monday] ?: 0
    val more = listOfNotNull(
        "지난 4주의 정원이 완성돼서 정원 탭에 걸렸어요. 이번 주부터 새 정원이에요.".takeIf { seasonOf(monday, journey.start) != seasonOf(today, journey.start) },
        "남긴 우산 ${saved}개가 나비가 되어 정원에 왔어요.".takeIf { saved > 0 },
        "지난주는 재미있었나요?",
    ).joinToString(" ")
    ListRow(
        if (flowers > 0) "지난주에는 꽃이 ${flowers}송이 피었어요" else "지난주에도 정원을 돌봤어요", modifier, support = more,
        below = {
            Row(Modifier.align(Alignment.End).padding(end = 6.dp, bottom = 6.dp)) {
                listOf(R.drawable.face_1 to "별로", R.drawable.face_2 to "괜찮음", R.drawable.face_3 to "재미있음").forEachIndexed { i, (face, label) ->
                    IconAction(face, label, Modifier.size(52.dp), gardenColors.leaf) {
                        model.setPref(Prefs.FUN + monday, "${i + 1}")
                        if (i == 0) model.say("소리나 이어온 날수를 끄고 켜며 맞춰보세요.", "설정 열기") { model.open(Page.Settings) }
                    }
                }
            }
        },
    )
}
