package dev.mseok.harugarden.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mseok.harugarden.AppModel
import dev.mseok.harugarden.Page
import dev.mseok.harugarden.R
import dev.mseok.harugarden.data.EVERY_DAY
import dev.mseok.harugarden.data.Garden
import dev.mseok.harugarden.data.Habit
import dev.mseok.harugarden.data.Kind
import dev.mseok.harugarden.data.Store
import java.time.LocalTime
import kotlinx.serialization.json.Json

/** What can be drawn for a habit, with the names a screen reader says. Eighteen, so that every row of the grid is full. */
private val ICONS = listOf(
    "💊" to "알약", "🧠" to "카드", "💪" to "링 운동", "🚶" to "신발", "💧" to "물방울", "📖" to "책", "🧘" to "명상", "🛏️" to "침대", "✍️" to "연필",
    "🎸" to "기타", "🧹" to "빗자루", "🥗" to "샐러드", "☀️" to "해", "🦷" to "이", "🌙" to "달", "❤️" to "하트", "🪴" to "화분", "⭐" to "별",
)
internal const val MON_WED_FRI = 0b0010101
private const val WORKDAYS = 0b0011111
private const val WEEKEND = 0b1100000

internal val PRESETS = listOf(
    Habit(kind = Kind.MEDICATION, name = "혈압약", icon = "💊", anchor = "아침 먹고 나서", reminder = 8 * 60 + 30, created = 0),
    Habit(kind = Kind.ANKI, name = "Anki", icon = "🧠", created = 0),
    Habit(kind = Kind.WORKOUT, name = "오늘의 운동", icon = "💪", days = MON_WED_FRI, created = 0),
    Habit(kind = Kind.HABIT, name = "10분 걷기", icon = "🚶", created = 0),
    Habit(kind = Kind.HABIT, name = "책 읽기", icon = "📖", created = 0),
    Habit(kind = Kind.HABIT, name = "제시간에 눕기", icon = "🌙", created = 0),
)
private val MORE = listOf(
    Habit(kind = Kind.HABIT, name = "물 한 잔", icon = "💧", anchor = "일어나자마자", created = 0),
    Habit(kind = Kind.HABIT, name = "스트레칭", icon = "🧘", anchor = "자기 전에", created = 0),
    Habit(kind = Kind.HABIT, name = "일기 한 줄", icon = "✍️", anchor = "자기 전에", created = 0),
)
private val ANCHORS = listOf("아침 먹고" to "아침 먹고 나서", "점심 먹고" to "점심 먹고 나서", "저녁 먹고" to "저녁 먹고 나서", "자기 전에" to "자기 전에")
private val CARDS = listOf(1, 3, 5, 10, 15, 20, 30, 40, 50, 75, 100, 150, 200, 300, 500, 999)

fun daysText(days: Int): String = when (days) {
    EVERY_DAY -> "매일"
    WORKDAYS -> "평일"
    WEEKEND -> "주말"
    else -> WEEKDAYS.filterIndexed { i, _ -> days shr i and 1 == 1 }.joinToString("·")
}

private val HabitSaver = Saver<Habit?, String>({ Json.encodeToString(it) }, { Json.decodeFromString<Habit?>(it) })

/** The habit as it can be stored, or null while a new one has no name. An emptied name falls back to the old one. */
private fun Habit.fit(first: Habit?): Habit? {
    val name = name.trim().ifEmpty { first?.name ?: if (kind == Kind.MEDICATION && reminder != null) "약" else return null }
    return copy(name = name, anchor = anchor.trim(), note = note.trim())
}

private fun receipt(before: Habit?, after: Habit): String = when {
    before == null -> "${josa(after.name, "을", "를")} 더했어요"
    after.archived != null && before.archived == null -> "${josa(after.name, "을", "를")} 목록에서 뺐어요"
    after.reminder != before.reminder -> reminderReceipt(after)
    else -> "${josa(after.name, "을", "를")} 고쳤어요"
}
fun reminderReceipt(habit: Habit): String = habit.reminder?.let { "${habit.name} 알림을 ${minuteOfDay(it)}에 맞췄어요" } ?: "${habit.name} 알림을 껐어요"

/**
 * There is nothing to press to save: whatever is on the screen is written when it is left, by the arrow, a gesture, a
 * notification or because Android closes the app. One message afterwards can take all of it back.
 */
@Composable
fun HabitEditor(model: AppModel, original: Habit?, today: Long, onClose: () -> Unit) {
    val garden = model.garden.collectAsStateWithLifecycle().value ?: return
    val first by rememberSaveable(stateSaver = HabitSaver) { mutableStateOf(original) }
    var draft by rememberSaveable(stateSaver = HabitSaver) { mutableStateOf(original) }
    var kept by rememberSaveable(stateSaver = HabitSaver) { mutableStateOf(original) }
    // A new habit gets its number before its name. However often it is written, and even if Android closes the app in between, it stays one habit.
    val habit = draft ?: return AddHabit(model, garden, today, { new -> draft = new.copy(id = (garden.habits.maxOfOrNull { it.id } ?: 0) + 1) }, onClose)
    val untouched = first == null && habit.copy(id = 0) == blank(habit.kind, today)

    suspend fun Store.keep() {
        val next = draft?.fit(first) ?: return
        if (next == kept) return
        save(next)
        kept = next
    }
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true) model.act { keep() } }
    val open = Page.Edit(first?.id) in model.pages
    LaunchedEffect(open) {
        if (!open) model.act {
            keep()
            val before = first
            val after = kept
            if (after == null) { if (!untouched) model.say("이름이 없어서 더하지 않았어요.") }
            else if (after != before) model.say(receipt(before, after), "되돌리기") { model.act { if (before == null) forget(after.id) else putBack(before) } }
        }
    }
    BackHandler(untouched) { draft = null } // Back to the suggestions while nothing is lost.
    Editor(model, habit, first, { draft = it }, { model.act { if (first != null) keep() } }, onClose)
}

private fun blank(kind: Kind, today: Long) = if (kind == Kind.MEDICATION) Habit(kind = kind, name = "", icon = "💊", created = today) else Habit(kind = Kind.HABIT, name = "", icon = "⭐", created = today)

/** The usual ones are one tap away. Everything else starts from an empty page. */
@Composable
private fun AddHabit(model: AppModel, garden: Garden, today: Long, onEdit: (Habit) -> Unit, onClose: () -> Unit) = SubScreen("무엇을 더할까요?", onClose) {
    // There can be only one Anki and one workout, and what was stopped is taken up again instead of doubled.
    val ideas = remember(garden.habits) { (PRESETS + MORE).filter { idea -> idea.kind != Kind.MEDICATION && garden.habits.none { it.name == idea.name || it.kind != Kind.HABIT && it.kind == idea.kind } } }
    val stopped = garden.habits.filter { it.archived != null }
    Group {
        ListRow("직접 적기", index = 0, count = 2, leading = { Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(28.dp), gardenColors.leaf) }, onClick = { onEdit(blank(Kind.HABIT, today)) }, trailing = { Next() })
        ListRow(
            "약", index = 1, count = 2, icon = "💊", medicine = true,
            support = "먹은 시간을 남겨요. 꽃과는 따로예요.", onClick = { onEdit(blank(Kind.MEDICATION, today)) }, trailing = { Next(medColors.med) },
        )
    }
    if (ideas.isNotEmpty()) {
        SectionLabel("이런 건 어때요?")
        Group {
            ideas.forEachIndexed { i, idea ->
                ListRow(
                    idea.name, index = i, count = ideas.size, icon = idea.icon, support = idea.anchor.ifBlank { daysText(idea.days) }, clickLabel = "더하기",
                    onClick = {
                        model.act { val id = add(idea.copy(created = today)); model.say("${josa(idea.name, "을", "를")} 더했어요", "되돌리기") { model.act { forget(id) } } }
                        onClose()
                    },
                    trailing = { Icon(painterResource(R.drawable.ic_add), null, Modifier.padding(end = 10.dp).size(24.dp), gardenColors.leaf) },
                )
            }
        }
    }
    if (stopped.isNotEmpty()) StoppedHabits(model, stopped, onClose)
}

@Composable
fun StoppedHabits(model: AppModel, habits: List<Habit>, onRestart: () -> Unit = {}) {
    SectionLabel("그만둔 습관")
    Group {
        habits.forEachIndexed { i, habit ->
            ListRow(
                habit.name, index = i, count = habits.size, icon = habit.icon, iconTint = gardenColors.inkSoft, content = gardenColors.inkSoft,
                onClick = {
                    model.act { restart(habit) }
                    model.say("${josa(habit.name, "을", "를")} 다시 시작했어요", "되돌리기") { model.act { putBack(habit) } }
                    onRestart()
                },
                wrap = true, trailing = { Text("다시 시작", Modifier.padding(end = 12.dp), gardenColors.leaf, style = MaterialTheme.typography.labelLarge) },
            )
        }
    }
}

@Composable
private fun Editor(model: AppModel, habit: Habit, first: Habit?, onChange: (Habit) -> Unit, onTime: () -> Unit, onClose: () -> Unit) {
    val medicine = habit.kind == Kind.MEDICATION
    val accent = if (medicine) medColors.med else gardenColors.leaf
    var drawings by rememberSaveable { mutableStateOf(first == null) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val askNotifications = rememberNotificationPermission(model.sayWhenSilent())
    if (first == null) LaunchedEffect(Unit) { focus.requestFocus() }
    // Everything is kept on leaving, but whoever has just typed a name looks for a button.
    SubScreen(null, onClose, footer = if (first != null) null else ({ MainButton("더하기", enabled = habit.name.isNotBlank(), container = accent, content = if (medicine) medColors.onMed else gardenColors.onLeaf, onClick = onClose) })) {
        Row(Modifier.padding(top = 4.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(60.dp).clip(RoundedCornerShape(20.dp)).background(if (medicine) medColors.medSoft else gardenColors.leafSoft)
                    .clickable(onClickLabel = if (drawings) "그림 접기" else "그림 바꾸기", role = Role.Button) { drawings = !drawings }.semantics { contentDescription = "그림" },
                contentAlignment = Alignment.Center,
            ) { HabitIcon(habit.icon, tint = accent, size = 34.dp) }
            Spacer(Modifier.width(14.dp))
            NameField(habit.name, accent, Modifier.weight(1f).focusRequester(focus)) { onChange(habit.copy(name = it)) }
            IconAction(R.drawable.ic_edit, "이름 고치기", tint = gardenColors.inkSoft) { focus.requestFocus() }
        }
        AnimatedVisibility(drawings) { IconGrid(habit.icon, medicine, Modifier.padding(bottom = 12.dp)) { onChange(habit.copy(icon = it)) } }
        if (first?.archived != null) ListRow("그만둔 습관이에요", Modifier.padding(bottom = 12.dp), wrap = true, trailing = { TextButton({ model.act { restart(habit) }; onChange(first); onClose() }) { Text("다시 시작") } })
        if (medicine) Hint("약은 꽃이나 이어온 날수에 넣지 않고 따로 기록해요. 하루에 두 번 먹는 약은 아침 약, 저녁 약으로 하나씩 만들어 주세요.", Modifier.padding(bottom = 14.dp))
        Group {
            val count = if (medicine) 2 else 3
            ListRow(
                "알림", index = 0, count = count, onClick = { pickTime = true }, clickLabel = "시간 정하기", wrap = medicine,
                support = if (medicine && habit.reminder != null) "기록이 없으면 한 번 더 알려요" else null,
                trailing = {
                    Text(habit.reminder?.let(::minuteOfDay) ?: "없음", Modifier.padding(end = 4.dp), if (habit.reminder == null) gardenColors.inkSoft else accent, style = MaterialTheme.typography.titleMedium.tabular)
                    Next()
                },
            )
            if (!medicine) WeekdayRow(habit.days, habit.kind == Kind.WORKOUT, 1, count) { onChange(habit.copy(days = it)) }
            FieldRow("무엇을 하고 나서?", habit.anchor, "매일 하는 일 뒤에 붙이면 잊기 어려워요", accent, count - 1, count) { onChange(habit.copy(anchor = it.take(30))) }
        }
        if (habit.anchor.isBlank()) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ANCHORS.forEach { (short, anchor) -> Chip(short) { onChange(habit.copy(anchor = anchor)) } }
        }
        if (habit.kind == Kind.ANKI) ListRow(
            "이만큼 보면 오늘은 충분해요", Modifier.padding(top = 12.dp), support = "밀린 카드가 많아도 체크돼요. 다 끝내면 꽃에 금빛이 더해져요.",
            below = {
                Stepper("${habit.minCards}장", "적게", "많게", CARDS.lastOrNull { it < habit.minCards }?.let { { onChange(habit.copy(minCards = it)) } }, CARDS.firstOrNull { it > habit.minCards }?.let { { onChange(habit.copy(minCards = it)) } })
            },
        )
        if (medicine) {
            Spacer(Modifier.height(12.dp))
            FieldRow("빠뜨렸을 때 약사가 알려준 방법", habit.note, "들은 대로 적어두면 필요할 때 보여줘요", accent, 0, 1, lines = 6) { onChange(habit.copy(note = it.take(200))) }
            Hint("앱은 어떻게 하라고 정해주지 않아요.", Modifier.padding(top = 8.dp))
        }
        if (first != null && first.archived == null) TextButton({ removing = true }, Modifier.align(Alignment.CenterHorizontally).padding(top = 24.dp)) { Text("목록에서 빼기", color = MaterialTheme.colorScheme.error) }
    }
    if (pickTime) TimeDialog(
        LocalTime.ofSecondOfDay((habit.reminder ?: (8 * 60)) * 60L), "${habit.name.ifBlank { if (medicine) "약" else "습관" }} 알림",
        onPick = { onChange(habit.copy(reminder = it.hour * 60 + it.minute)); onTime(); pickTime = false; askNotifications() }, onDismiss = { pickTime = false },
        onClear = if (habit.reminder == null) null else { { onChange(habit.copy(reminder = null)); onTime(); pickTime = false } },
    )
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("${josa(first!!.name, "을", "를")} 목록에서 뺄까요?", style = MaterialTheme.typography.titleLarge) },
        text = { Text("오늘부터 목록과 알림에서 빠져요. 지금까지의 기록과 꽃은 그대로 남고, 언제든 다시 시작할 수 있어요.") },
        confirmButton = { TextButton({ onChange(habit.copy(archived = model.today.value)); removing = false; onClose() }) { Text("빼기", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ removing = false }) { Text("닫기") } },
    )
}

/** The name is the title of the screen, and can be typed over right there. */
@Composable
private fun NameField(name: String, accent: Color, modifier: Modifier, onChange: (String) -> Unit) {
    val keyboard = LocalFocusManager.current
    val style = MaterialTheme.typography.headlineLarge
    BasicTextField(
        name, { onChange(it.replace("\n", "").take(20)) }, modifier.heightIn(min = 48.dp).semantics { contentDescription = "이름" }, textStyle = style.copy(gardenColors.ink), maxLines = 3, cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { keyboard.clearFocus() },
        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { if (name.isEmpty()) Text("이름", color = gardenColors.inkSoft, style = style); field() } },
    )
}

@Composable
private fun IconGrid(selected: String, medicine: Boolean, modifier: Modifier = Modifier, onSelect: (String) -> Unit) = BoxWithConstraints(modifier.background(gardenColors.row, RoundedCornerShape(22.dp)).padding(8.dp)) {
    val columns = if (maxWidth >= 480.dp) 9 else 6
    Column(Modifier.selectableGroup()) {
        ICONS.chunked(columns).forEach { line ->
            Row {
                line.forEach { (icon, name) ->
                    val on = icon == selected
                    Box(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(16.dp)).background(if (!on) Color.Transparent else if (medicine) medColors.medSoft else gardenColors.leafSoft)
                            .selectable(on, role = Role.RadioButton) { onSelect(icon) }.semantics { contentDescription = name },
                        contentAlignment = Alignment.Center,
                    ) { HabitIcon(icon, tint = if (!on) gardenColors.inkSoft else if (medicine) medColors.med else gardenColors.leaf) }
                }
            }
        }
    }
}

/** Seven small flowers to switch on and off, with the usual weeks one tap away. */
@Composable
private fun WeekdayRow(days: Int, workout: Boolean, index: Int, count: Int, onChange: (Int) -> Unit) {
    var last by remember { mutableStateOf(false) }
    val usual = if (workout) listOf(MON_WED_FRI to "월수금", MON_WED_FRI shl 1 to "화목토", 0b0001001 to "월목") else listOf(EVERY_DAY to "매일", WORKDAYS to "평일", MON_WED_FRI to "월수금")
    ListRow(if (workout) "운동하는 날" else "하는 날", index = index, count = count, minHeight = 52.dp, below = {
        Choices(usual, days, Modifier.padding(horizontal = 12.dp)) { last = false; onChange(it) }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            WEEKDAYS.forEachIndexed { i, name ->
                val on = days shr i and 1 == 1
                val fill = animateFloatAsState(if (on) 1f else 0f, spring(0.6f, 800f), label = "weekday")
                val fits = with(LocalDensity.current) { minOf(15.sp.toPx(), 18.dp.toPx()).toSp() } // It has to stay inside its flower.
                val colors = gardenColors
                Box(
                    Modifier.weight(1f).height(48.dp).clip(CircleShape).toggleable(on, role = Role.Checkbox) { last = days == 1 shl i; if (!last) onChange(days xor (1 shl i)) }.semantics { contentDescription = "${name}요일" },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(44.dp)) { drawBlossom(fill.value, colors, tick = false, petal = colors.leaf) }
                    Text(name, Modifier.clearAndSetSemantics { }, if (on) colors.onLeaf else colors.inkSoft, fontSize = fits, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        if (last) Hint("하루는 골라야 해요.", Modifier.padding(start = 10.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
        else if (workout) Hint("근력 운동은 하루씩 쉬어가며 일주일에 2~3번이 좋아요. 쉬는 날은 계획대로 쉰 것으로 쳐요.", Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp))
    })
}

/** A line to write in, as one row of a group. The whole row can be touched. */
@Composable
private fun FieldRow(label: String, text: String, placeholder: String, accent: Color, index: Int, count: Int, lines: Int = 1, onChange: (String) -> Unit) {
    val keyboard = LocalFocusManager.current
    BasicTextField(
        text, onChange, Modifier.fillMaxWidth().clip(groupShape(index, count)).background(gardenColors.row).semantics { contentDescription = label },
        textStyle = MaterialTheme.typography.titleMedium.copy(gardenColors.ink), singleLine = lines == 1, maxLines = lines, cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(imeAction = if (lines == 1) ImeAction.Done else ImeAction.Default), keyboardActions = KeyboardActions { keyboard.clearFocus() },
        decorationBox = { field ->
            Column(Modifier.heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.Center) {
                Text(label, Modifier.clearAndSetSemantics { }, gardenColors.inkSoft, style = MaterialTheme.typography.bodySmall)
                Box { if (text.isEmpty()) Text(placeholder, color = gardenColors.inkSoft, style = MaterialTheme.typography.bodyMedium); field() }
            }
        },
    )
}

/** A small thing to pick or open that stands next to others. */
@Composable
fun Chip(text: String, container: Color = gardenColors.sunk, content: Color = gardenColors.ink, label: String? = null, onClick: () -> Unit) =
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, Modifier.background(container, CircleShape).padding(horizontal = 11.dp, vertical = 8.dp), content, style = MaterialTheme.typography.titleSmall.tabular)
    }

@Composable
private fun ColumnScope.Stepper(value: String, less: String, more: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?) = Row(Modifier.align(Alignment.End).padding(end = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    IconAction(R.drawable.ic_remove, less, Modifier.background(gardenColors.sunk, CircleShape), enabled = onLess != null) { onLess?.invoke() }
    Text(value, Modifier.widthIn(min = 62.dp).padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium.tabular)
    IconAction(R.drawable.ic_add, more, Modifier.background(gardenColors.sunk, CircleShape), enabled = onMore != null) { onMore?.invoke() }
}

/** A reminder that was just promised cannot come while notifications are off. */
@Composable
fun AppModel.sayWhenSilent(): (Boolean) -> Unit {
    val context = LocalContext.current
    return { if (garden.value?.let { context.canNotify(it) } == false) say("알림이 꺼져 있어서 아직 알려드릴 수 없어요.", "켜기") { context.openNotificationSettings() } }
}

/** Asks for notifications the moment a reminder is set, which is when the reason is obvious. */
@Composable
fun rememberNotificationPermission(onAnswer: (Boolean) -> Unit = {}): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onAnswer)
    return { if (Build.VERSION.SDK_INT >= 33) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else onAnswer(true) }
}
